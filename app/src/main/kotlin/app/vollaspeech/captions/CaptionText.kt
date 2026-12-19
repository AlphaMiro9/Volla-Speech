package app.vollaspeech.captions

import java.lang.Character.UnicodeScript

/** What the subtitle window shows: the line being spoken and the one before it. */
data class CaptionLines(val previous: String = "", val current: String = "") {

    companion object {
        /** Two short lines; a Chinese, Japanese or Thai character takes the room of two. */
        private const val WIDTH = 80
        private val ENDS = ".?!…。？！।۔؟։።។။".toSet()
        private val UNSPACED = setOf(
            UnicodeScript.HAN, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA, UnicodeScript.THAI, UnicodeScript.LAO,
            UnicodeScript.MYANMAR, UnicodeScript.KHMER,
        )

        /**
         * The end of [text] as subtitles. Every sentence starts a new one, and so does what no longer fits; counted from
         * the start of the text, so words never move to another line while more are spoken.
         */
        fun of(text: String): CaptionLines {
            var previous = ""
            val line = StringBuilder()
            var width = 0
            var ended = false
            for (word in words(text)) {
                // without its space, which the newest word does not have yet
                if (line.isNotEmpty() && (ended || width + width(word.trimEnd()) > WIDTH)) {
                    previous = line.trim().toString()
                    line.clear()
                    width = 0
                }
                line.append(word)
                width += width(word)
                ended = word.trimEnd().lastOrNull() in ENDS
            }
            return CaptionLines(previous, line.trim().toString())
        }

        /** [text] cut where a line may break: after a space, and between the characters of unspaced scripts. */
        private fun words(text: String): List<String> = buildList {
            var start = 0
            for (i in text.indices) {
                val c = text[i]
                if (c.isWhitespace() || unspaced(c) && text.getOrNull(i + 1)?.let(::unspaced) == true || c in ENDS && c > '\u3000') {
                    add(text.substring(start, i + 1))
                    start = i + 1
                }
            }
            if (start < text.length) add(text.substring(start))
        }.filter { it.isNotBlank() }

        private fun width(s: String) = s.sumOf { c -> if (unspaced(c)) 2L else 1L }.toInt()

        private fun unspaced(c: Char) = UnicodeScript.of(c.code) in UNSPACED
    }
}
