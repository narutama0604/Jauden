package com.music.bitchord.ui

/**
 * A tiny in-memory cache for addon search answers.
 *
 * Lossless catalogues can be slow enough that repeating the same query feels
 * like starting over. Keeping the last few answers for a few minutes makes
 * back-and-forth searching immediate without pretending the catalogue never
 * changes: entries expire, the cache is bounded, and empty answers are not
 * stored by the caller.
 */
internal class AddonSearchCache<T>(
    private val maxEntries: Int,
    private val ttlMs: Long,
) {
    private data class Entry<T>(val storedAtMs: Long, val value: T)

    private val entries = object : LinkedHashMap<String, Entry<T>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry<T>>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(key: String, nowMs: Long = System.currentTimeMillis()): T? {
        val entry = entries[key] ?: return null
        if (nowMs - entry.storedAtMs > ttlMs) {
            entries.remove(key)
            return null
        }
        return entry.value
    }

    @Synchronized
    fun put(key: String, value: T, nowMs: Long = System.currentTimeMillis()) {
        entries[key] = Entry(nowMs, value)
    }
}
