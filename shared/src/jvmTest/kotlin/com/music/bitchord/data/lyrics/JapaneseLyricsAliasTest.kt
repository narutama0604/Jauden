package com.music.bitchord.data.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class JapaneseLyricsAliasTest {

    @Test
    fun `english alias needs close duration and the same version`() {
        val body = """
            {"results":[
              {"trackName":"Kirari (Live)","artistName":"Fujii Kaze","collectionName":"Live","trackTimeMillis":245000},
              {"trackName":"Kirari","artistName":"Fujii Kaze","collectionName":"Kirari - Single","trackTimeMillis":245400},
              {"trackName":"Kirari","artistName":"Someone Else","collectionName":"Other","trackTimeMillis":260000}
            ]}
        """.trimIndent()

        val alias = JapaneseLyricsAlias.parse(body, "きらり", "藤井風", 245_000)

        assertEquals("Kirari", alias?.title)
        assertEquals("Fujii Kaze", alias?.artist)
    }

    @Test
    fun `alias is not borrowed on title alone without duration`() {
        val body = """
            {"results":[
              {"trackName":"Kirari","artistName":"Fujii Kaze","trackTimeMillis":245000}
            ]}
        """.trimIndent()

        assertNull(JapaneseLyricsAlias.parse(body, "きらり", "藤井風", 0L))
    }
}
