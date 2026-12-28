package com.music.bitchord.data.lyrics

import com.music.bitchord.data.search.JapaneseTrackMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.Collections
import kotlin.math.abs

/**
 * The English catalogue spelling of a Japanese track, from Apple's public
 * iTunes Search API.
 *
 * Sonata's useful trick was not replacing the track: the Japanese title and
 * artist remain the primary lyrics query, and this alias is only a second
 * spelling for providers whose indexes file the recording in English. An
 * alias is accepted only when its duration is within three seconds and its
 * Live / Remix / Acoustic-style version markers agree with the original.
 */
internal object JapaneseLyricsAlias {

    data class Alias(val title: String, val artist: String, val album: String?)

    private const val REMEMBERED = 100
    private val remembered: MutableMap<String, Alias?> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Alias?>(REMEMBERED, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, Alias?>) = size > REMEMBERED
        },
    )

    suspend fun lookup(title: String, artist: String, durationMs: Long): Alias? {
        if (!JapaneseTrackMatcher.needsAlias(title, artist)) return null
        val key = JapaneseTrackMatcher.dedupeKey(title, artist, durationMs)
        synchronized(remembered) {
            if (remembered.containsKey(key)) return remembered[key]
        }
        val found = withContext(Dispatchers.IO) {
            val term = listOf(
                JapaneseTrackMatcher.cleanTitle(title),
                JapaneseTrackMatcher.cleanArtist(artist),
            ).filter { it.isNotBlank() }.joinToString(" ")
            val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
                .addQueryParameter("entity", "song")
                .addQueryParameter("limit", "10")
                .addQueryParameter("country", "us")
                .addQueryParameter("term", term)
                .build()
            lyricsGet(url.toString())?.let { parse(it, title, artist, durationMs) }
        }
        remembered[key] = found
        return found
    }

    internal fun parse(body: String, title: String, artist: String, durationMs: Long): Alias? {
        val results = runCatching {
            (lyricsJson.parseToJsonElement(body) as? JsonObject)?.get("results") as? JsonArray
        }.getOrNull() ?: return null
        val wantedTitle = JapaneseTrackMatcher.compactKey(JapaneseTrackMatcher.cleanTitle(title))
        val wantedArtist = JapaneseTrackMatcher.compactKey(JapaneseTrackMatcher.cleanArtist(artist))
        return results.mapNotNull { it as? JsonObject }
            .mapNotNull { item ->
                val aliasTitle = item.string("trackName")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val aliasArtist = item.string("artistName")?.takeIf { it.isNotBlank() } ?: artist
                val aliasDuration = item["trackTimeMillis"]?.jsonPrimitive?.longOrNull ?: -1L
                if (!JapaneseTrackMatcher.sameVersion(title, aliasTitle)) return@mapNotNull null
                val durationDelta = if (durationMs > 0L && aliasDuration > 0L) {
                    abs(aliasDuration - durationMs)
                } else {
                    null
                }
                if (durationDelta != null && durationDelta > 3_000L) return@mapNotNull null
                if (durationDelta == null) {
                    // Without a duration, an unrelated English title is too
                    // easy to borrow. A shared artist spelling is the least
                    // evidence that this is the same catalogue entry.
                    val aliasArtistKey = JapaneseTrackMatcher.compactKey(aliasArtist)
                    if (wantedArtist.isEmpty() || aliasArtistKey.isEmpty() ||
                        (wantedArtist !in aliasArtistKey && aliasArtistKey !in wantedArtist)
                    ) {
                        return@mapNotNull null
                    }
                }
                val sameSpelling =
                    JapaneseTrackMatcher.compactKey(aliasTitle) == wantedTitle &&
                        JapaneseTrackMatcher.compactKey(aliasArtist) == wantedArtist
                if (sameSpelling) return@mapNotNull null
                Alias(
                    title = JapaneseTrackMatcher.cleanTitle(aliasTitle),
                    artist = JapaneseTrackMatcher.cleanArtist(aliasArtist),
                    album = item.string("collectionName")?.takeIf { it.isNotBlank() },
                ) to (durationDelta ?: Long.MAX_VALUE)
            }
            .minByOrNull { it.second }
            ?.first
    }

    private fun JsonObject.string(name: String): String? =
        this[name]?.jsonPrimitive?.contentOrNull
}
