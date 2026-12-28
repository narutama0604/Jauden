package com.music.bitchord.data.lyrics

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.Charset

/**
 * Lyrics sitting beside an existing local audio file.
 *
 * Downloads already record their sidecar URI, but a library the listener
 * brought with them has no such record: `Song.flac` may simply have
 * `Song.ttml`, `Song.lrc`, or the double-extension `Song.lrc.txt` next to it.
 * This discovers those files from the audio path MediaStore exposes. It is
 * deliberately same-stem only; guessing by title across a folder could put
 * another recording's words on this one.
 */
object LocalSidecarLyrics {

    private const val MAX_BYTES = 8 * 1024 * 1024
    private val WORD_STAMP = Regex("""<\d{1,3}:\d{2}[.:]\d{2,3}>""")
    private val EXTENSIONS = listOf(".ttml", ".lrc", ".lrc.txt")

    suspend fun forLocalFile(
        context: Context,
        localUri: String?,
        localPath: String?,
    ): LyricsRepository.Result? = withContext(Dispatchers.IO) {
        val path = localPath?.takeIf { it.isNotBlank() }
            ?: localUri?.let { pathOf(context, it) }
            ?: return@withContext null
        candidateFiles(path).firstNotNullOfOrNull { file ->
            val content = read(file) ?: return@firstNotNullOfOrNull null
            LyricsRepository.offline(content, formatFor(file.name, content))
        }
    }

    internal fun candidateFiles(audioPath: String): List<File> {
        val audio = File(audioPath)
        val parent = audio.parentFile ?: return emptyList()
        val stem = audio.name.substringBeforeLast('.', audio.name)
        if (stem.isBlank()) return emptyList()
        return EXTENSIONS.map { File(parent, stem + it) }
            .filter { it.isFile && it.length() in 1..MAX_BYTES.toLong() }
    }

    internal fun formatFor(fileName: String, content: String): LyricsArtifactFormat = when {
        fileName.endsWith(".ttml", ignoreCase = true) ||
            content.trimStart().startsWith("<tt", ignoreCase = true) -> LyricsArtifactFormat.TTML
        WORD_STAMP.containsMatchIn(content) -> LyricsArtifactFormat.ENHANCED_LRC
        else -> LyricsArtifactFormat.LRC
    }

    internal fun decode(bytes: ByteArray): String {
        val utf8 = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        // Older Japanese LRC files are often Shift_JIS. UTF-8 decoding of
        // those leaves replacement characters throughout; only then is the
        // second decoding worth trying.
        return if (utf8.count { it == '\uFFFD' } >= 3) {
            runCatching {
                bytes.toString(Charset.forName("Shift_JIS")).removePrefix("\uFEFF")
            }.getOrDefault(utf8)
        } else {
            utf8
        }
    }

    private fun read(file: File): String? = runCatching {
        if (!file.isFile || file.length() !in 1..MAX_BYTES.toLong()) return null
        decode(file.readBytes()).takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun pathOf(context: Context, localUri: String): String? {
        val uri = runCatching { Uri.parse(localUri) }.getOrNull() ?: return null
        if (uri.scheme == "file") return uri.path
        if (uri.scheme != "content") return null
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()
    }
}
