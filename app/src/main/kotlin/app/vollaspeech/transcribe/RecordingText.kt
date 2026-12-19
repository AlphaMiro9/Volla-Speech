package app.vollaspeech.transcribe

import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToLong

/** One subtitle; times in milliseconds. */
data class Cue(val start: Long, val end: Long, val text: String)

/** What a recording says, as far as it is recognized. */
data class RecordingText(val text: String = "", val cues: List<Cue> = emptyList(), val lang: String = "") {

    operator fun plus(piece: Piece) = RecordingText(text + piece.text, cues + piece.cues, piece.lang.ifEmpty { lang })

    /** The subtitles in the SubRip format, which every video player reads. */
    fun toSrt(): String = buildString {
        cues.forEachIndexed { i, c ->
            append(i + 1).append('\n')
            append(srtTime(c.start)).append(" --> ").append(srtTime(c.end)).append('\n')
            append(c.text).append("\n\n")
        }
    }

    private fun srtTime(ms: Long) =
        String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
}

/** What is new since the last piece (see `file.rs` `Piece`). */
data class Piece(
    val text: String,
    val cues: List<Cue>,
    val lang: String,
    /** How far the recording is recognized (ms). */
    val position: Long,
    val done: Boolean,
    val error: String?,
) {
    companion object {
        fun parse(json: String): Piece {
            val o = JSONObject(json)
            val cues = o.getJSONArray("cues")
            return Piece(
                text = o.getString("text"),
                cues = List(cues.length()) { i ->
                    val c = cues.getJSONObject(i)
                    Cue(millis(c.getDouble("start")), millis(c.getDouble("end")), c.getString("text"))
                },
                lang = o.getString("lang"),
                position = millis(o.getDouble("position")),
                done = o.getBoolean("done"),
                error = if (o.isNull("error")) null else o.getString("error"),
            )
        }

        private fun millis(seconds: Double) = (seconds * 1000).roundToLong()
    }
}
