package app.vollaspeech.captions

import app.vollaspeech.engine.MicRecorder
import app.vollaspeech.engine.NativeEngine
import app.vollaspeech.engine.Transcript
import org.json.JSONObject
import kotlin.math.sqrt

/**
 * Turns an endless stream of audio into subtitles. Recognition runs only while there is sound: it starts with the first
 * loud chunk (and the half second before it) and ends after a while of silence, so a paused video costs nothing.
 *
 * All calls come from the audio thread, [close] once after the last of them.
 */
internal class CaptionListener(
    private val config: String,
    private val onText: (CaptionLines, lang: String) -> Unit,
) : AutoCloseable {
    private var session = 0L
    private var lang = ""
    /** The line a new session goes on from. */
    private var before = ""
    private var transcript = Transcript.Empty
    private var quiet = 0
    private val recent = ArrayDeque<ShortArray>()

    fun onAudio(pcm: ShortArray, n: Int) {
        quiet = if (loudness(pcm, n) >= SOUND) 0 else quiet + n
        if (session == 0L) {
            recent.addLast(pcm.copyOf(n))
            if (recent.size > PRE_ROLL) recent.removeFirst()
            if (quiet > 0) return
            start()
            recent.forEach { NativeEngine.nativePush(session, it, it.size) }
            recent.clear()
        } else {
            NativeEngine.nativePush(session, pcm, n)
        }
        val json = NativeEngine.nativePoll(session)
        if (json.isNotEmpty()) {
            val t = Transcript.parse(json)
            t.error?.let(::error)
            transcript = t
            if (t.lang.isNotEmpty()) lang = t.lang
            if (t.latest.isNotBlank()) show()
        }
        val sentenceOver = transcript.open.isEmpty() && transcript.pending.isEmpty()
        when {
            quiet >= END_AFTER -> {
                stop()
                before = ""
                onText(CaptionLines(), lang)
            }
            // a film without a break: its text would only grow
            sentenceOver && quiet > 0 && transcript.committed.length > LONG -> stop()
        }
    }

    private fun show() {
        val lines = CaptionLines.of(transcript.latest)
        onText(if (lines.previous.isEmpty()) lines.copy(previous = before) else lines, lang)
    }

    private fun start() {
        // goes on in the language just heard
        val c = if (lang.isEmpty()) config else JSONObject(config).put("start_lang", lang).toString()
        session = NativeEngine.nativeStart(c)
        transcript = Transcript.Empty
    }

    private fun stop() {
        if (session == 0L) return
        before = CaptionLines.of(transcript.latest).current
        NativeEngine.nativeCancel(session)
        session = 0
    }

    override fun close() = stop()

    private companion object {
        const val RATE = 16_000
        /** About -50 dBFS: quieter than any speech one can follow, louder than silence. */
        const val SOUND = 100.0
        /** Chunks kept from before the sound: half a second. */
        const val PRE_ROLL = RATE / 2 / MicRecorder.CHUNK
        const val END_AFTER = 5 * RATE
        const val LONG = 1_500

        fun loudness(pcm: ShortArray, n: Int): Double {
            var sum = 0.0
            for (i in 0 until n) sum += pcm[i].toDouble() * pcm[i]
            return sqrt(sum / n.coerceAtLeast(1))
        }
    }
}
