package com.voxly.core.util

import android.icu.text.Transliterator
import java.math.BigInteger
import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * The single source of truth for ordering names in the app.
 *
 * Every list that sorts by name and every alphabetical index bar derive from the
 * same key produced here:
 *
 *  1. Digits-leading names form the `0` block, ordered by their numeric value
 *     (`7 Rings` < `21 Guns` < `2012年的第一场雪`).
 *  2. Latin-leading names (Han converted to pinyin, diacritics folded to ASCII)
 *     form the `A`–`Z` block. Spaces and punctuation do not take part in the
 *     primary comparison, so `A-Lin` is "alin" and `《阿刁》` is "adiao".
 *  3. Everything else is the `#` block and always sorts last: titles containing
 *     non-Latin, non-Han letters (Cyrillic, Greek, kana, Hangul, …) and
 *     symbol/emoji-only names. Script titles are grouped by writing system and
 *     ordered with that language's collator, then symbol-only names, then the
 *     pinned [UNKNOWN_SORT_KEY].
 *
 * Keys are plain strings whose UTF-16 order is the display order, so precomputed
 * keys (e.g. `AlbumGroup.sortKey`) can be compared cheaply. Descending order is
 * not the reverse of the key list: letters come first (Z→A), then digits, and
 * the `#` block stays last. Use [compareSortKeys] / [sortedByName] for that.
 */
object SortUtil {

    // Rank prefixes order the buckets in ascending order. All are below any
    // printable character so they can never collide with primary-key text.
    private const val RANK_DIGIT = '\u0001'
    private const val RANK_LETTER = '\u0002'
    private const val RANK_OTHER = '\u0003'
    private const val RANK_UNKNOWN = '\u0004'

    /** Separator lower than any char that can appear in a primary key. */
    private const val SEPARATOR = '\u0000'

    /** Pinned after every real name in both ascending and descending order. */
    const val UNKNOWN_SORT_KEY: String = "\u0004"

    private const val CACHE_LIMIT = 10_000

    /** Sort key cache keyed by raw display name. */
    private val keyCache = ConcurrentHashMap<String, String>(256)

    /**
     * ICU transliterator for Han→Latin conversion. Transliterator instances are
     * not thread-safe and creation parses rule tables, so one is kept per thread.
     */
    private val hanLatin: ThreadLocal<Transliterator?> = ThreadLocal.withInitial {
        try {
            Transliterator.getInstance("Han-Latin; Latin-Ascii")
        } catch (e: Exception) {
            null
        }
    }

    /** Per-thread collators for the script groups of the `#` bucket. */
    private val collators: ThreadLocal<MutableMap<ScriptGroup, Collator>> = ThreadLocal.withInitial {
        mutableMapOf()
    }

    /**
     * Returns the sort key for [input]. The natural order of these keys is the
     * ascending display order of the names they were produced from.
     */
    fun sortKey(input: String): String {
        keyCache[input]?.let { return it }
        val key = buildSortKey(input)
        if (keyCache.size < CACHE_LIMIT) {
            keyCache[input] = key
        }
        return key
    }

    /**
     * Returns the alphabetical index-bar label for [input]: the first letter of
     * its primary key (`A`–`Z`), `0` for a digit-leading name, or `#`.
     *
     * Derived from [sortKey], so the label can never disagree with the position
     * the name sorts to.
     */
    fun indexLabel(input: String): Char {
        val key = sortKey(input)
        return when (key[0]) {
            RANK_DIGIT -> '0'
            RANK_LETTER -> key[1].uppercaseChar()
            else -> '#'
        }
    }

    /** Compares two raw names in display order (ascending or descending). */
    fun compareNames(a: String, b: String, descending: Boolean = false): Int =
        compareSortKeys(sortKey(a), sortKey(b), descending)

    /**
     * Compares two [sortKey] values in display order.
     *
     * Descending keeps [UNKNOWN_SORT_KEY] pinned last, puts letters before
     * digits, keeps `#` last, and reverses the order within each block.
     */
    fun compareSortKeys(a: String, b: String, descending: Boolean = false): Int {
        if (!descending) return a.compareTo(b)

        val rankA = a.firstOrNull() ?: RANK_UNKNOWN
        val rankB = b.firstOrNull() ?: RANK_UNKNOWN
        if (rankA == RANK_UNKNOWN || rankB == RANK_UNKNOWN) {
            return rankA.compareTo(rankB)
        }
        if (rankA != rankB) {
            return descendingBucketRank(rankA).compareTo(descendingBucketRank(rankB))
        }
        return -a.compareTo(b)
    }

    /** Clears the sort-key cache. */
    fun clearCache() {
        keyCache.clear()
    }

    private fun descendingBucketRank(rank: Char): Int = when (rank) {
        RANK_LETTER -> 0
        RANK_DIGIT -> 1
        else -> 2
    }

    private fun buildSortKey(input: String): String {
        val normalized = Normalizer.normalize(input, Normalizer.Form.NFKC)
        val tieBreak = normalized.lowercase(Locale.ROOT)

        val foreignGroup = detectForeignGroup(normalized)
        if (foreignGroup != null) {
            return buildOtherKey(normalized, tieBreak, foreignGroup)
        }

        val primary = foldLatin(romanizeHan(normalized))
        if (primary.isEmpty()) {
            return buildOtherKey(normalized, tieBreak, ScriptGroup.SYMBOLS)
        }

        return if (primary[0] in '0'..'9') {
            val digitEnd = primary.indexOfFirst { it !in '0'..'9' }
                .let { if (it < 0) primary.length else it }
            val digits = BigInteger(primary.substring(0, digitEnd)).toString()
            val rest = primary.substring(digitEnd)
            buildString {
                append(RANK_DIGIT)
                // Fixed-width digit count makes more digits sort as a larger number.
                append(digits.length.toString().padStart(4, '0'))
                append(digits)
                append(SEPARATOR)
                append(rest)
                append(SEPARATOR)
                append(tieBreak)
            }
        } else {
            buildString {
                append(RANK_LETTER)
                append(primary)
                append(SEPARATOR)
                append(tieBreak)
            }
        }
    }

    private fun buildOtherKey(normalized: String, tieBreak: String, group: ScriptGroup): String {
        val collationText = if (group == ScriptGroup.SYMBOLS) {
            ""
        } else {
            val collator = collators.get()!!.getOrPut(group) {
                Collator.getInstance(group.locale).apply { strength = Collator.PRIMARY }
            }
            encodeCollationKey(collator.getCollationKey(normalized).toByteArray())
        }
        return buildString {
            append(RANK_OTHER)
            append(group.rank)
            append(collationText)
            append(SEPARATOR)
            append(tieBreak)
        }
    }

    /** Maps collation bytes into chars 1..256 so string order equals byte order. */
    private fun encodeCollationKey(bytes: ByteArray): String {
        val chars = CharArray(bytes.size) { index ->
            ((bytes[index].toInt() and 0xFF) + 1).toChar()
        }
        return String(chars)
    }

    /**
     * Detects whether [text] contains letters from scripts outside Latin/Han.
     * Such titles belong to the `#` block as a whole — Han inside a Japanese
     * title must not be half-transliterated into pinyin while kana stays raw.
     */
    private fun detectForeignGroup(text: String): ScriptGroup? {
        var hasKana = false
        var hasHangul = false
        var firstForeign: Character.UnicodeScript? = null
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (!Character.isLetter(cp)) continue
            when (val script = Character.UnicodeScript.of(cp)) {
                Character.UnicodeScript.HIRAGANA,
                Character.UnicodeScript.KATAKANA -> hasKana = true
                Character.UnicodeScript.HANGUL -> hasHangul = true
                Character.UnicodeScript.LATIN,
                Character.UnicodeScript.HAN,
                Character.UnicodeScript.COMMON,
                Character.UnicodeScript.INHERITED -> Unit
                else -> if (firstForeign == null) firstForeign = script
            }
        }
        return when {
            hasKana -> ScriptGroup.JAPANESE
            hasHangul -> ScriptGroup.HANGUL
            firstForeign == null -> null
            else -> firstForeign.toGroup()
        }
    }

    private fun Character.UnicodeScript.toGroup(): ScriptGroup = when (this) {
        Character.UnicodeScript.CYRILLIC -> ScriptGroup.CYRILLIC
        Character.UnicodeScript.GREEK -> ScriptGroup.GREEK
        Character.UnicodeScript.HEBREW -> ScriptGroup.HEBREW
        Character.UnicodeScript.ARABIC -> ScriptGroup.ARABIC
        Character.UnicodeScript.DEVANAGARI -> ScriptGroup.DEVANAGARI
        Character.UnicodeScript.THAI -> ScriptGroup.THAI
        else -> ScriptGroup.OTHER_SCRIPT
    }

    /**
     * Transliterates contiguous Han runs to pinyin, leaving every other code
     * point untouched so punctuation and symbols never turn into letters.
     */
    private fun romanizeHan(text: String): String {
        var transliterator: Transliterator? = null
        var transliteratorLoaded = false
        val out = StringBuilder(text.length + 16)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val charCount = Character.charCount(cp)
            if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN) {
                val start = i
                i += charCount
                while (i < text.length) {
                    val next = text.codePointAt(i)
                    if (Character.UnicodeScript.of(next) != Character.UnicodeScript.HAN) break
                    i += Character.charCount(next)
                }
                val run = text.substring(start, i)
                if (!transliteratorLoaded) {
                    transliterator = hanLatin.get()
                    transliteratorLoaded = true
                }
                out.append(
                    transliterator?.let { t ->
                        try {
                            t.transliterate(run)
                        } catch (e: Exception) {
                            run
                        }
                    } ?: run
                )
            } else {
                out.appendCodePoint(cp)
                i += charCount
            }
        }
        return out.toString()
    }

    /**
     * Keeps only ASCII letters and digits: lowercases, folds diacritics and
     * common Latin ligatures, normalises decimal digits, drops whitespace,
     * punctuation and symbols. This is the primary key for the 0/A–Z blocks.
     */
    private fun foldLatin(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (cp < 128) {
                when (val c = cp.toChar()) {
                    in 'A'..'Z' -> out.append(c.lowercaseChar())
                    in 'a'..'z', in '0'..'9' -> out.append(c)
                }
                continue
            }
            if (Character.isDigit(cp)) {
                out.append('0' + Character.digit(cp, 10))
                continue
            }
            if (!Character.isLetter(cp)) continue

            val expansion = LATIN_EXPANSIONS[cp]
            if (expansion != null) {
                out.append(expansion)
                continue
            }
            val decomposed = Normalizer.normalize(
                String(Character.toChars(cp)),
                Normalizer.Form.NFD
            )
            for (c in decomposed) {
                when (c) {
                    in 'a'..'z' -> out.append(c)
                    in 'A'..'Z' -> out.append(c.lowercaseChar())
                }
            }
        }
        return out.toString()
    }

    /**
     * Writing-system groups inside the `#` block, in their fixed display order.
     * Collation order within each group comes from that language's collator;
     * symbol/emoji-only names have no collator and compare by code point.
     */
    private enum class ScriptGroup(val rank: Char, val locale: Locale) {
        CYRILLIC('\u0001', Locale.forLanguageTag("ru")),
        GREEK('\u0002', Locale.forLanguageTag("el")),
        HEBREW('\u0003', Locale.forLanguageTag("he")),
        ARABIC('\u0004', Locale.forLanguageTag("ar")),
        DEVANAGARI('\u0005', Locale.forLanguageTag("hi")),
        THAI('\u0006', Locale.forLanguageTag("th")),
        JAPANESE('\u0007', Locale.forLanguageTag("ja")),
        HANGUL('\u0008', Locale.forLanguageTag("ko")),
        OTHER_SCRIPT('\u0009', Locale.ROOT),
        SYMBOLS('\u000A', Locale.ROOT)
    }

    /** Latin letters that do not decompose to an ASCII base letter. */
    private val LATIN_EXPANSIONS: Map<Int, String> = mapOf(
        'ß'.code to "ss", 'ẞ'.code to "ss",
        'æ'.code to "ae", 'Æ'.code to "ae",
        'œ'.code to "oe", 'Œ'.code to "oe",
        'ø'.code to "o", 'Ø'.code to "o",
        'ł'.code to "l", 'Ł'.code to "l",
        'đ'.code to "d", 'Đ'.code to "d",
        'ð'.code to "d", 'Ð'.code to "d",
        'þ'.code to "th", 'Þ'.code to "th",
        'ħ'.code to "h", 'Ħ'.code to "h",
        'ı'.code to "i", 'İ'.code to "i",
        'ŋ'.code to "n", 'Ŋ'.code to "n",
        'ŧ'.code to "t", 'Ŧ'.code to "t",
        'ƀ'.code to "b", 'Ƀ'.code to "b",
        'ƶ'.code to "z", 'Ƶ'.code to "z",
        'ɍ'.code to "r", 'Ɍ'.code to "r",
        'ɏ'.code to "y", 'Ɏ'.code to "y"
    )
}

/**
 * Sorts items by the display name returned from [nameOf] using the shared name
 * ordering. Sort keys are computed once per item (O(n log n) pure key compares,
 * no transliteration inside the comparator) and ties keep the original order.
 */
fun <T> Iterable<T>.sortedByName(
    descending: Boolean = false,
    nameOf: (T) -> String
): List<T> {
    val keyed = map { item -> item to SortUtil.sortKey(nameOf(item)) }
    return keyed
        .sortedWith(Comparator { a, b -> SortUtil.compareSortKeys(a.second, b.second, descending) })
        .map { it.first }
}
