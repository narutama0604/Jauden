package com.music.bitchord.data.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JapaneseTrackMatcherTest {

    @Test
    fun `width kana spacing and punctuation fold together`() {
        assertEquals(
            JapaneseTrackMatcher.compactKey("藤井 風"),
            JapaneseTrackMatcher.compactKey("藤井風"),
        )
        assertEquals(
            JapaneseTrackMatcher.compactKey("キラリ"),
            JapaneseTrackMatcher.compactKey("きらり"),
        )
        assertEquals(
            JapaneseTrackMatcher.compactKey("何なんｗ"),
            JapaneseTrackMatcher.compactKey("何なんw"),
        )
    }

    @Test
    fun `credits are removed but recording versions remain`() {
        assertEquals("きらり", JapaneseTrackMatcher.cleanTitle("きらり (feat. Someone)"))
        assertEquals("きらり (Live)", JapaneseTrackMatcher.cleanTitle("きらり (Live) [Official Video]"))
        assertFalse(JapaneseTrackMatcher.sameVersion("きらり", "きらり (Knopha Remix)"))
        assertTrue(JapaneseTrackMatcher.sameVersion("きらり ライブ", "きらり (Live)"))
    }

    @Test
    fun `query variants keep the original first and cover kana and spacing`() {
        val variants = JapaneseTrackMatcher.queryVariants("藤井 風 きらり")
        assertEquals("藤井 風 きらり", variants.first())
        assertTrue(variants.any { JapaneseTrackMatcher.compactKey(it) == JapaneseTrackMatcher.compactKey("藤井風キラリ") })
    }

    @Test
    fun `search score prefers kana-equivalent title and artist`() {
        val wanted = JapaneseTrackMatcher.Track("きらり", "藤井風")
        val other = JapaneseTrackMatcher.Track("きらり (Knopha Remix)", "藤井風")
        assertTrue(
            JapaneseTrackMatcher.searchScore("藤井 風 キラリ", wanted) >
                JapaneseTrackMatcher.searchScore("藤井 風 キラリ", other),
        )
    }

    @Test
    fun `lyrics candidate accepts romanised artist only with close duration`() {
        val wanted = JapaneseTrackMatcher.Track("きらり", "藤井風", durationMs = 245_000)
        assertTrue(
            JapaneseTrackMatcher.matchesLyricsCandidate(
                wanted,
                JapaneseTrackMatcher.Track("きらり", "Fujii Kaze", durationMs = 245_400),
            ),
        )
        assertFalse(
            JapaneseTrackMatcher.matchesLyricsCandidate(
                wanted,
                JapaneseTrackMatcher.Track("きらり", "別人", durationMs = 250_000),
            ),
        )
    }

    @Test
    fun `lyrics candidate rejects a different recording version`() {
        val wanted = JapaneseTrackMatcher.Track("きらり", "藤井風", durationMs = 245_000)
        assertFalse(
            JapaneseTrackMatcher.matchesLyricsCandidate(
                wanted,
                JapaneseTrackMatcher.Track("きらり (Live)", "藤井風", durationMs = 245_000),
            ),
        )
    }
}
