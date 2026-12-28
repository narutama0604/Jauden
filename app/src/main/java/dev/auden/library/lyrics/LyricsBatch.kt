package dev.auden.library.lyrics

import android.content.Context
import com.music.bitchord.R
import com.music.bitchord.data.lyrics.EmbeddedLyrics
import com.music.bitchord.data.lyrics.LocalSidecarLyrics
import com.music.bitchord.data.lyrics.LyricsRepository
import com.music.bitchord.data.lyrics.LyricsSerializer
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.search.JapaneseTrackMatcher
import com.music.bitchord.download.Downloads
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.model.Song
import dev.auden.library.JobNotification
import dev.auden.library.SongIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

/**
 * Finds lyrics for a whole album, playlist or folder in the background and keeps them, so they are there
 * offline later. Lyrics already on the device — a stored variant, a same-stem sidecar, or embedded words —
 * are imported or recognised first. Online misses are remembered for a week so repeating a batch does not
 * spend the same provider requests on tracks nobody has lyrics for.
 *
 * Reports on a notification as it goes; a batch is long enough that nobody should have to watch the screen.
 */
object LyricsBatch {
    private const val PARALLELISM = 3
    private const val PER_SONG_MS = 40_000L
    /** Leaves time to keep what was found when the word-synced search runs long. */
    private const val SETTLE_MS = PER_SONG_MS - 3_000L
    private const val NOTIFICATION_ID = 0x9300
    private const val MISS_PREFS = "lyrics_batch_misses"
    private const val MISS_TTL_MS = 7L * 24 * 60 * 60 * 1_000

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    fun start(context: Context, songs: List<Song>, title: String) {
        if (_running.value || songs.isEmpty()) return
        _running.value = true
        val app = context.applicationContext
        scope.launch {
            val notification = JobNotification(app, NOTIFICATION_ID, app.getString(R.string.lyrics_batch_title, title))
            try {
                val sources = AppSettings.lyricsSources.value
                val order = AppSettings.lyricsSourceOrder.value
                val todo = songs.distinctBy { LyricsStore.key(it) }
                if (todo.isEmpty()) {
                    notification.finish(app.getString(R.string.lyrics_batch_title, title), app.getString(R.string.lyrics_batch_nothing))
                    return@launch
                }
                notification.indeterminate(app.getString(R.string.identifying_starting))
                val gate = Semaphore(PARALLELISM)
                val done = AtomicInteger()
                val found = AtomicInteger()
                coroutineScope {
                    todo.map { song ->
                        async {
                            gate.withPermit {
                                val durationMs = (SongIdentity.seconds(song.durationText) ?: 0) * 1000L
                                val key = LyricsStore.key(song)
                                val alreadyKept = LyricsStore.variants(app, key)
                                val local = if (alreadyKept.none { it.synced }) {
                                    localLyrics(app, song)
                                } else {
                                    null
                                }
                                local?.artifact?.let {
                                    LyricsStore.save(
                                        app,
                                        key,
                                        it,
                                        makeActive = LyricsStore.activeProvider(app, key) == null,
                                    )
                                }
                                val keptSynced = alreadyKept.any { it.synced } ||
                                    local?.lines?.any { it.timeMs > 0L } == true
                                val keptWordSynced = alreadyKept.any { it.wordSynced } ||
                                    local?.lines?.any { it.isWordSynced } == true
                                val enough = keptWordSynced ||
                                    (keptSynced && !AppSettings.prioritizeSyllableSync.value)
                                val missKey = missKey(song, durationMs)
                                val result = if (enough || durationMs <= 0L || recentlyMissed(app, missKey)) {
                                    null
                                } else {
                                    withTimeoutOrNull(PER_SONG_MS) {
                                        runCatching {
                                            LyricsRepository.lyrics(
                                                videoId = song.videoId, title = song.title, artist = song.artist,
                                                durationMs = durationMs,
                                                album = song.albumName, sources = sources, order = order,
                                                prioritizeSyllableSync = AppSettings.prioritizeSyllableSync.value,
                                                settleAfterMs = SETTLE_MS,
                                            )
                                        }.getOrNull()
                                    }
                                }
                                val resultArtifact = result?.artifact
                                if (resultArtifact != null) {
                                    LyricsStore.save(app, key, resultArtifact, makeActive = true)
                                    Downloads.replaceLyrics(app, song, resultArtifact)
                                    clearMiss(app, missKey)
                                } else if (!enough && durationMs > 0L && !recentlyMissed(app, missKey)) {
                                    rememberMiss(app, missKey)
                                }
                                if (enough || resultArtifact != null) found.incrementAndGet()
                                val n = done.incrementAndGet()
                                notification.progress(app.getString(R.string.identifying_progress, n, todo.size), n, todo.size)
                            }
                        }
                    }.awaitAll()
                }
                notification.finish(
                    app.getString(R.string.lyrics_batch_done_title, title),
                    app.getString(R.string.lyrics_batch_done_text, found.get(), todo.size - found.get()),
                )
            } finally {
                _running.value = false
            }
        }
    }

    private suspend fun localLyrics(context: Context, song: Song): LyricsRepository.Result? {
        LocalSidecarLyrics.forLocalFile(context, song.localUri, song.localPath)?.let { return it }
        val embedded = song.localUri?.let { EmbeddedLyrics.forUri(context, it) } ?: return null
        val artifact = LyricsSerializer.fromLines(LyricsSource.LRCLIB, embedded) ?: return null
        return LyricsRepository.Result(LyricsSource.LRCLIB, embedded, artifact)
    }

    private fun missKey(song: Song, durationMs: Long): String {
        val identity = song.videoId + "|" +
            JapaneseTrackMatcher.dedupeKey(song.title, song.artist, durationMs)
        return MessageDigest.getInstance("SHA-256")
            .digest(identity.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun recentlyMissed(context: Context, key: String): Boolean {
        val at = context.getSharedPreferences(MISS_PREFS, Context.MODE_PRIVATE).getLong(key, 0L)
        return at > 0L && System.currentTimeMillis() - at < MISS_TTL_MS
    }

    private fun rememberMiss(context: Context, key: String) {
        context.getSharedPreferences(MISS_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(key, System.currentTimeMillis())
            .apply()
    }

    private fun clearMiss(context: Context, key: String) {
        context.getSharedPreferences(MISS_PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(key)
            .apply()
    }
}
