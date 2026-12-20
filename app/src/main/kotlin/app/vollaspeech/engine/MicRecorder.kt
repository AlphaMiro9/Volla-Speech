package app.vollaspeech.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Raw 16 kHz mono microphone capture on its own high-priority thread.
 *
 * Uses the VOICE_RECOGNITION source: no automatic gain or noise suppression that would distort what the model hears.
 * Another [source] of the same format (what other apps play) takes its place for live subtitles.
 * Delivers 40 ms chunks: small enough for instant feedback, large enough to keep JNI overhead negligible.
 */
internal class MicRecorder(
    private val onChunk: (ShortArray, Int) -> Unit,
    /** Opens the source at a sample rate: [SAMPLE_RATE], or 48 kHz if that stays without sound. */
    private val source: (rate: Int) -> AudioRecord = ::microphone,
    /** How long the source may deliver nothing at all (silence is sound too); null if that is normal for it. */
    private val patienceMs: Long? = NO_SOUND_MS,
    private val onError: (Throwable) -> Unit,
) {

    @Volatile private var running = false
    private var thread: Thread? = null

    fun start(context: Context): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        val first = try {
            open(SAMPLE_RATE)
        } catch (e: RuntimeException) { // not supported, no longer allowed, or in use
            onError(e)
            return false
        }
        running = true
        thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            try {
                capture(first)
            } catch (t: Throwable) {
                if (running) onError(t)
            }
        }, "volla-mic").apply { start() }
        return true
    }

    private fun open(rate: Int): AudioRecord {
        val record = source(rate)
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("microphone unavailable")
        }
        return record
    }

    /**
     * Capture thread. Without any sound it goes on at 48 kHz, the rate most apps record with: the phone's audio system
     * handles the two separately, and one can be stuck while the other works.
     */
    private fun capture(first: AudioRecord) {
        val out = ShortArray(CHUNK)
        try {
            first.deliver(out, SAMPLE_RATE) { onChunk(out, CHUNK) }
        } catch (e: NoSoundException) {
            Log.w(TAG, "no sound at 16 kHz, trying 48 kHz", e)
            val raw = ShortArray(CHUNK * Decimator.FACTOR)
            val decimator = Decimator()
            open(SAMPLE_RATE * Decimator.FACTOR).deliver(raw, SAMPLE_RATE * Decimator.FACTOR) {
                decimator.run(raw, out)
                onChunk(out, CHUNK)
            }
        }
    }

    /** Records into [buf] until stopped, then releases the source whatever happened. */
    private fun AudioRecord.deliver(buf: ShortArray, rate: Int, onFull: () -> Unit) {
        try {
            startRecording()
            val reader = ChunkReader(buf, rate / 1000, patienceMs, read = { to, from, n ->
                read(to, from, n, AudioRecord.READ_NON_BLOCKING)
            })
            while (reader.next { running }) onFull()
        } finally {
            try {
                stop()
            } catch (_: IllegalStateException) {
                // never started
            }
            release()
        }
    }

    /** Stops capturing and waits for the capture thread (at most one chunk). */
    fun stop() {
        running = false
        val t = thread ?: return
        thread = null
        if (t !== Thread.currentThread()) t.join(500)
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHUNK = 640 // 40 ms
        private const val TAG = "MicRecorder"
        private const val NO_SOUND_MS = 1_500L

        @SuppressLint("MissingPermission") // checked in start()
        private fun microphone(rate: Int): AudioRecord {
            val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            return AudioRecord(
                if (rate == SAMPLE_RATE) MediaRecorder.AudioSource.VOICE_RECOGNITION else MediaRecorder.AudioSource.MIC,
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                // a full second of headroom: a busy UI thread or GC pause never drops audio
                maxOf(minBuf, rate * 2),
            )
        }
    }
}
