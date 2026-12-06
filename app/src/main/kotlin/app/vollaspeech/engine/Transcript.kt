package app.vollaspeech.engine

import org.json.JSONObject

/**
 * What the recognizer has heard so far. The three parts already carry their separating spaces, so the full text is
 * just their concatenation.
 *
 * @property committed final words; they only change once, when the session ends (punctuation and casing pass).
 * @property open the open sentence, re-decoded with full context (likely right).
 * @property tail the newest streaming words (least sure).
 */
data class Transcript(
    val committed: String = "",
    val open: String = "",
    val tail: String = "",
    val lang: String = "",
    val ready: Boolean = false,
    val done: Boolean = false,
    val error: String? = null,
) {
    val text: String get() = committed + open + tail
    val isEmpty: Boolean get() = committed.isEmpty() && open.isEmpty() && tail.isEmpty()

    companion object {
        val Empty = Transcript()

        fun parse(json: String): Transcript {
            val o = JSONObject(json)
            return Transcript(
                committed = o.optString("committed"),
                open = o.optString("open"),
                tail = o.optString("tail"),
                lang = o.optString("lang"),
                ready = o.optBoolean("ready"),
                done = o.optBoolean("done"),
                error = if (o.isNull("error")) null else o.optString("error"),
            )
        }
    }
}
