package com.music.bitchord

import com.music.bitchord.ui.AddonSearchCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddonSearchCacheTest {
    @Test
    fun `returns a fresh entry and expires an old one`() {
        val cache = AddonSearchCache<String>(maxEntries = 4, ttlMs = 1_000)
        cache.put("query", "rows", nowMs = 10_000)

        assertEquals("rows", cache.get("query", nowMs = 10_999))
        assertNull(cache.get("query", nowMs = 11_001))
    }

    @Test
    fun `evicts the least recently used entry`() {
        val cache = AddonSearchCache<String>(maxEntries = 2, ttlMs = 10_000)
        cache.put("a", "A", nowMs = 0)
        cache.put("b", "B", nowMs = 1)
        assertEquals("A", cache.get("a", nowMs = 2))
        cache.put("c", "C", nowMs = 3)

        assertEquals("A", cache.get("a", nowMs = 4))
        assertNull(cache.get("b", nowMs = 4))
        assertEquals("C", cache.get("c", nowMs = 4))
    }
}
