package com.music.bitchord.data.search

import com.music.bitchord.data.sources.TrackMatcher
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Sonata-style Japanese track identification, kept independent of any one
 * catalogue so song search, addon search, offline search and lyrics lookup
 * can all make the same decision about what counts as the same recording.
 *
 * The important distinction is between packaging and a different recording:
 * credits and upload labels are removed, while Live / Remix / Acoustic and
 * similar version markers are retained and compared explicitly.
 */
object JapaneseTrackMatcher {

    data class Track(
        val title: String,
        val artist: String,
        val album: String? = null,
        val durationMs: Long = 0L,
    )

    private val whitespace = Regex("""\s+""")
    private val combiningMarks = Regex("""\p{Mn}+""")
    private val trackNumber = Regex("""^\s*\d{1,3}\s*[-._]\s*(?=\S)""")
    private val credits = listOf(
        Regex("""\s*[(\[（]\s*(feat|ft|featuring|with)\b[^)\]）]*[)\]）]""", RegexOption.IGNORE_CASE),
        Regex("""\s+(feat|ft|featuring)\.?\s+.*$""", RegexOption.IGNORE_CASE),
        Regex(
            """\s*[(\[（]\s*(official\s*)?(music\s*)?(video|audio|visuali[sz]er|lyrics?\s*video|lyrics?|m/?v|hd|hq|4k|full\s*song)\s*[)\]）]""",
            RegexOption.IGNORE_CASE,
        ),
        Regex("""\s*[(\[（]\s*official\s*[)\]）]""", RegexOption.IGNORE_CASE),
    )

    private val versionPatterns: List<Pair<String, Regex>> = listOf(
        "live" to Regex("""\blive\b|ライブ|ライヴ""", RegexOption.IGNORE_CASE),
        "remix" to Regex("""\bremix\b|リミックス""", RegexOption.IGNORE_CASE),
        "acoustic" to Regex("""\bacoustic\b|アコースティック|弾き語り""", RegexOption.IGNORE_CASE),
        "instrumental" to Regex("""\binstrumental\b|\binst\.?\b|インスト""", RegexOption.IGNORE_CASE),
        "karaoke" to Regex("""\bkaraoke\b|カラオケ""", RegexOption.IGNORE_CASE),
        "demo" to Regex("""\bdemo\b|デモ""", RegexOption.IGNORE_CASE),
        "sped" to Regex("""\bsped\s*up\b|倍速""", RegexOption.IGNORE_CASE),
        "slowed" to Regex("""\bslowed\b|低速""", RegexOption.IGNORE_CASE),
        "cover" to Regex("""\bcover\b|カバー|歌ってみた""", RegexOption.IGNORE_CASE),
        "remaster" to Regex("""\bremaster(?:ed)?\b|リマスター""", RegexOption.IGNORE_CASE),
    )

    /** A title with credits and upload packaging removed; version markers stay. */
    fun cleanTitle(title: String): String {
        var cleaned = Normalizer.normalize(title, Normalizer.Form.NFKC).replace(trackNumber, "")
        credits.forEach { cleaned = it.replace(cleaned, " ") }
        return cleaned.replace(whitespace, " ").trim().trimEnd(',', '-', '–', '—').trim()
            .ifBlank { Normalizer.normalize(title, Normalizer.Form.NFKC).trim() }
    }

    /** An artist credit with width and generated-channel packaging normalised. */
    fun cleanArtist(artist: String): String =
        Normalizer.normalize(artist, Normalizer.Form.NFKC)
            .removeSuffix(" - Topic")
            .replace(whitespace, " ")
            .trim()

    /**
     * Search text in one comparable form: NFKC, lower case, katakana folded to
     * hiragana, accents removed, and punctuation turned into word gaps.
     */
    fun normalize(text: String): String {
        val folded = Normalizer.normalize(text, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .map { char ->
                when (char) {
                    in 'ァ'..'ヶ' -> (char.code - 0x60).toChar()
                    'ヰ' -> 'ゐ'
                    'ヱ' -> 'ゑ'
                    'ヲ' -> 'を'
                    'ン' -> 'ん'
                    else -> char
                }
            }
            .joinToString("")
        val withoutMarks = Normalizer.normalize(folded, Normalizer.Form.NFD).replace(combiningMarks, "")
        return withoutMarks
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .replace(whitespace, " ")
            .trim()
    }

    /** [normalize] with every gap removed, for names whose spacing is unstable. */
    fun compactKey(text: String): String = normalize(text).replace(" ", "")

    fun containsJapanese(text: String): Boolean = text.any { char ->
        char.code in 0x3040..0x30FF || char.code in 0x3400..0x9FFF || char.code in 0xFF66..0xFF9D
    }

    /** Whether an English catalogue alias is worth looking up for this track. */
    fun needsAlias(title: String, artist: String): Boolean =
        (title + artist).any { it.code > 0x2FF }

    /**
     * Query spellings worth sending to a catalogue, best first. The original
     * always leads; expansions only cover width, kana and spacing variation.
     */
    fun queryVariants(query: String, limit: Int = 5): List<String> {
        val original = query.trim()
        if (original.isEmpty()) return emptyList()
        val nfkc = Normalizer.normalize(original, Normalizer.Form.NFKC).replace(whitespace, " ").trim()
        val candidates = listOf(
            original,
            nfkc,
            toHiragana(nfkc),
            toKatakana(nfkc),
            nfkc.replace(" ", ""),
            cleanTitle(nfkc),
            TrackMatcher.romajiOf(nfkc),
        )
        return candidates
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { compactKey(it) }
            .take(limit.coerceAtLeast(1))
    }

    fun titleVariants(title: String): List<String> = queryVariants(cleanTitle(title), limit = 4)

    fun artistVariants(artist: String): List<String> {
        val cleaned = cleanArtist(artist)
        return listOf(cleaned, cleaned.replace(" ", ""), toHiragana(cleaned), toKatakana(cleaned))
            .filter { it.isNotBlank() }
            .distinctBy { compactKey(it) }
    }

    /** Version markers that identify a different recording or arrangement. */
    fun versionSignature(title: String): Set<String> =
        versionPatterns.filter { (_, pattern) -> pattern.containsMatchIn(title) }.map { it.first }.toSet()

    fun sameVersion(firstTitle: String, secondTitle: String): Boolean =
        versionSignature(firstTitle) == versionSignature(secondTitle)

    /**
     * A stable identity for merging the same recording returned by several
     * catalogues. Duration is bucketed coarsely because services disagree by
     * a second or two; unknown duration stays its own bucket.
     */
    fun dedupeKey(title: String, artist: String, durationMs: Long = 0L): String {
        val durationBucket = if (durationMs > 0L) (durationMs / 2_000L).toString() else "?"
        return compactKey(cleanTitle(title)) + "|" + compactKey(cleanArtist(artist)) + "|" + durationBucket
    }

    /**
     * Higher is a better answer to a free-text [query]. This is deliberately
     * not a boolean filter: catalogue search is allowed to return neighbouring
     * tracks, and the job here is to put the intended Japanese spelling first.
     */
    fun searchScore(query: String, candidate: Track): Int {
        val queryKey = compactKey(query)
        if (queryKey.isEmpty()) return 0
        val titleKey = compactKey(cleanTitle(candidate.title))
        val artistKey = compactKey(cleanArtist(candidate.artist))
        val albumKey = compactKey(candidate.album.orEmpty())
        val combined = titleKey + artistKey + albumKey
        val romajiQueryKey = compactKey(TrackMatcher.romajiOf(query))
        val tokens = normalize(query).split(' ').filter { it.isNotEmpty() }.map { compactKey(it) }

        var score = 0
        when {
            titleKey == queryKey -> score += 120
            artistKey == queryKey -> score += 110
            titleKey.startsWith(queryKey) -> score += 90
            artistKey.startsWith(queryKey) -> score += 80
            queryKey in titleKey -> score += 70
            queryKey in artistKey -> score += 60
            queryKey in albumKey -> score += 35
        }
        if (tokens.isNotEmpty() && tokens.all { it in combined }) score += 45
        if (tokens.isNotEmpty() && tokens.all { it in titleKey }) score += 25
        if (tokens.isNotEmpty() && tokens.all { it in artistKey }) score += 20
        if (titleKey.isNotEmpty() && titleKey in queryKey) score += 30
        if (artistKey.isNotEmpty() && artistKey in queryKey) score += 25
        if (romajiQueryKey.isNotEmpty() && romajiQueryKey != queryKey) {
            when {
                titleKey == romajiQueryKey -> score += 100
                artistKey == romajiQueryKey -> score += 90
                romajiQueryKey in titleKey -> score += 60
                romajiQueryKey in artistKey -> score += 50
            }
        }
        return score
    }

    /**
     * Whether [candidate] is close enough to [wanted] to borrow its lyrics.
     * Artist spelling may differ completely between Japanese and romanised
     * catalogues, so an exact title plus a duration within one second is
     * accepted even then; a version mismatch never is.
     */
    fun matchesLyricsCandidate(
        wanted: Track,
        candidate: Track,
        durationToleranceMs: Long = 8_000L,
    ): Boolean {
        if (!sameVersion(wanted.title, candidate.title)) return false
        val wantedTitle = compactKey(cleanTitle(wanted.title))
        val candidateTitle = compactKey(cleanTitle(candidate.title))
        if (wantedTitle.isEmpty() || candidateTitle.isEmpty()) return false
        val titleMatches = wantedTitle == candidateTitle ||
            wantedTitle in candidateTitle ||
            candidateTitle in wantedTitle
        if (!titleMatches) return false

        val durationKnown = wanted.durationMs > 0L && candidate.durationMs > 0L
        val durationDelta = if (durationKnown) abs(wanted.durationMs - candidate.durationMs) else null
        if (durationDelta != null && durationDelta > durationToleranceMs) return false

        val wantedArtist = compactKey(cleanArtist(wanted.artist))
        val candidateArtist = compactKey(cleanArtist(candidate.artist))
        val artistMatches = wantedArtist.isNotEmpty() && candidateArtist.isNotEmpty() &&
            (wantedArtist == candidateArtist || wantedArtist in candidateArtist || candidateArtist in wantedArtist)
        return artistMatches || (durationDelta != null && durationDelta <= 1_000L)
    }

    /** Candidate ordering for lyrics: exact title, artist, then closest duration. */
    fun lyricsScore(wanted: Track, candidate: Track): Int {
        if (!matchesLyricsCandidate(wanted, candidate)) return Int.MIN_VALUE
        var score = 0
        if (compactKey(cleanTitle(wanted.title)) == compactKey(cleanTitle(candidate.title))) score += 100
        if (compactKey(cleanArtist(wanted.artist)) == compactKey(cleanArtist(candidate.artist))) score += 60
        if (wanted.durationMs > 0L && candidate.durationMs > 0L) {
            score += (30 - (abs(wanted.durationMs - candidate.durationMs) / 1_000L).toInt()).coerceAtLeast(0)
        }
        return score
    }

    private fun toHiragana(text: String): String = text.map { char ->
        when (char) {
            in 'ァ'..'ヶ' -> (char.code - 0x60).toChar()
            'ヰ' -> 'ゐ'
            'ヱ' -> 'ゑ'
            'ヲ' -> 'を'
            'ン' -> 'ん'
            else -> char
        }
    }.joinToString("")

    private fun toKatakana(text: String): String = text.map { char ->
        when (char) {
            in 'ぁ'..'ゖ' -> (char.code + 0x60).toChar()
            'ゐ' -> 'ヰ'
            'ゑ' -> 'ヱ'
            'を' -> 'ヲ'
            'ん' -> 'ン'
            else -> char
        }
    }.joinToString("")
}
