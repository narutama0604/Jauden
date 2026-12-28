package com.music.bitchord

import com.music.bitchord.data.lyrics.LocalSidecarLyrics
import com.music.bitchord.data.lyrics.LyricsArtifactFormat
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.charset.Charset
import kotlin.io.path.createTempDirectory

class LocalSidecarLyricsTest {

    @Test
    fun `same stem ttml lrc and double extension are discovered in order`() {
        val dir = createTempDirectory().toFile()
        try {
            File(dir, "Song.flac").writeBytes(byteArrayOf(1))
            File(dir, "Song.lrc.txt").writeText("[00:01.00]line")
            File(dir, "Song.lrc").writeText("[00:01.00]line")
            File(dir, "Song.ttml").writeText("<tt></tt>")
            File(dir, "Other.lrc").writeText("[00:01.00]other")

            assertEquals(
                listOf("Song.ttml", "Song.lrc", "Song.lrc.txt"),
                LocalSidecarLyrics.candidateFiles(File(dir, "Song.flac").path).map { it.name },
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `word stamped lrc is recognised as enhanced`() {
        assertEquals(
            LyricsArtifactFormat.ENHANCED_LRC,
            LocalSidecarLyrics.formatFor("Song.lrc", "[00:01.00]<00:01.00>word"),
        )
        assertEquals(
            LyricsArtifactFormat.LRC,
            LocalSidecarLyrics.formatFor("Song.lrc.txt", "[00:01.00]line"),
        )
    }

    @Test
    fun `shift jis lyrics are decoded`() {
        val text = "日本語の歌詞です"
        assertEquals(
            text,
            LocalSidecarLyrics.decode(text.toByteArray(Charset.forName("Shift_JIS"))),
        )
    }
}
