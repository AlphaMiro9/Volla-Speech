package app.vollaspeech.engine

import org.json.JSONObject

/**
 * What the recognizer has heard so far. The parts already carry their separating spaces, so the text is just their
 * concatenation.
 *
 * @property committed final words; they only change once, when the session ends (punctuation and casing pass).
 * @property open the words of the open sentence that have settled; the newest ones are still guesses and not in it.
 * @property pending all of the open sentence, guesses included; empty if [open] has it all.
 */
data class Transcript(
    val committed: String = "",
    val open: String = "",
    val pending: String = "",
    val lang: String = "",
    /** [lang] is certain, not just where the session started. */
    val sure: Boolean = false,
    val ready: Boolean = false,
    val done: Boolean = false,
    val error: String? = null,
) {
    val text: String get() = committed + open
    /** [text] with the words that have not settled yet, for when there is no time left to wait for them. */
    val latest: String get() = committed + pending.ifEmpty { open }

    /** How many characters at the end of [latest] have not settled yet: they show at once, but faded. */
    val unsure: Int get() = latest.length - latest.commonPrefixWith(text).length

    companion object {
        val Empty = Transcript()

        fun parse(json: String): Transcript {
            val o = JSONObject(json)
            return Transcript(
                committed = o.optString("committed"),
                open = o.optString("open"),
                pending = o.optString("pending"),
                lang = o.optString("lang"),
                sure = o.optBoolean("sure"),
                ready = o.optBoolean("ready"),
                done = o.optBoolean("done"),
                error = if (o.isNull("error")) null else o.optString("error"),
            )
        }
    }
}
