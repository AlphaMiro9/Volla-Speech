package app.vollaspeech.settings

/** The user's own words (names, technical terms), which recognition prefers where it hears something like them. */
object Dictionary {
    /** The recognizer takes no more than this many. */
    const val MAX_WORDS = 64
    const val MAX_LENGTH = 40

    /** [word] as it is kept: one line, single spaces; null if there is nothing to recognize in it. */
    fun clean(word: String): String? =
        word.trim().split(WHITESPACE).joinToString(" ").takeIf { it.length <= MAX_LENGTH && it.any(Char::isLetter) }

    /** [words] with [word] first. One that is there already, written alike or not, is replaced. */
    fun add(words: List<String>, word: String): List<String> {
        val clean = clean(word) ?: return words
        val others = words.filterNot { it.equals(clean, ignoreCase = true) }
        return if (others.size >= MAX_WORDS) words else listOf(clean) + others
    }

    /**
     * The word someone put right with another keyboard: what is [after] in place of something like it [before].
     * Null for anything else: text added or removed, whole sentences rewritten, only capitals or punctuation changed.
     */
    fun corrected(before: String, after: String): String? {
        val old = before.split(WHITESPACE).filter(String::isNotEmpty)
        val new = after.split(WHITESPACE).filter(String::isNotEmpty)
        val shorter = minOf(old.size, new.size)
        var start = 0
        while (start < shorter && old[start] == new[start]) start++
        var end = 0
        while (end < shorter - start && old[old.size - 1 - end] == new[new.size - 1 - end]) end++
        val wrong = old.subList(start, old.size - end)
        val right = new.subList(start, new.size - end)
        if (wrong.size !in 1..MAX_FIXED_WORDS || right.size !in 1..MAX_FIXED_WORDS) return null
        val word = clean(right.joinToString(" ").trim { !it.isLetterOrDigit() })?.takeIf { it.length > 2 } ?: return null
        val heard = wrong.joinToString(" ").trim { !it.isLetterOrDigit() }
        // what was misheard sounds alike, so it is spelled alike too; another word altogether was a change of mind
        val changes = distance(heard.lowercase(), word.lowercase())
        return word.takeIf { changes > 0 && changes * 3 <= maxOf(heard.length, word.length) * 2 }
    }

    /** How many characters to add, drop or replace to get from [a] to [b]. */
    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length) {
                next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            row = next
        }
        return row[b.length]
    }

    private const val MAX_FIXED_WORDS = 3
    private val WHITESPACE = Regex("\\s+")
}
