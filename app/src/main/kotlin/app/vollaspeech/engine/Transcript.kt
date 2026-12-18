package app.vollaspeech.engine

import org.json.JSONObject

/**
 * What the recognizer has heard so far. The parts already carry their separating spaces, so the text is just their
 * concatenation.
 *
 * @property committed final words; they only change once, when the session ends (punctuation and casing pass).
 * @property open the words of the open sentence that have settled; the newest ones are still guesses and not in it.
 * @property pending all of the open sentence, guesses included; empty if [open] has it all.
 * @property sure the start of the open sentence that the full-context pass confirmed; the rest may still change.
 */
data class Transcript(
    val committed: String = "",
    val open: String = "",
    val pending: String = "",
    val sure: String = "",
    val lang: String = "",
    val ready: Boolean = false,
    val done: Boolean = false,
    val error: String? = null,
) {
    val text: String get() = committed + open
    /** [text] with the words that have not settled yet, for when there is no time left to wait for them. */
    val latest: String get() = committed + pending.ifEmpty { open }

    /** How many characters at the end of [text] are not confirmed yet. */
    val unsure: Int get() = open.length - open.commonPrefixWith(sure).length

    /** The same with the words that have not settled yet shown as well. */
    fun unsettled(): Transcript = if (pending.isEmpty()) this else copy(open = pending, pending = "")

    companion object {
        val Empty = Transcript()

        fun parse(json: String): Transcript {
            val o = JSONObject(json)
            return Transcript(
                committed = o.optString("committed"),
                open = o.optString("open"),
                pending = o.optString("pending"),
                sure = o.optString("sure"),
                lang = o.optString("lang"),
                ready = o.optBoolean("ready"),
                done = o.optBoolean("done"),
                error = if (o.isNull("error")) null else o.optString("error"),
            )
        }
    }
}
