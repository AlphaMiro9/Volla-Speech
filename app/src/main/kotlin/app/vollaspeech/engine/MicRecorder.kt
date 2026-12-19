package app.vollaspeech.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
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
    private val source: () -> AudioRecord = ::microphone,
    private val onError: (Throwable) -> Unit,
) {

    @Volatile private var running = false
    private var thread: Thread? = null

    fun start(context: Context): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        val record = try {
            source()
        } catch (e: RuntimeException) { // not supported, or no longer allowed
            onError(e)
            return false
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            onError(IllegalStateException("microphone unavailable"))
            return false
        }
        running = true
        thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val buf = ShortArray(CHUNK)
            try {
                record.startRecording()
                while (running) {
                    val n = record.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                    if (n < 0) throw IllegalStateException("AudioRecord.read: $n")
                    if (n > 0 && running) onChunk(buf, n)
                }
            } catch (t: Throwable) {
                if (running) onError(t)
            } finally {
                try {
                    record.stop()
                } catch (_: IllegalStateException) {
                    // never started
                }
                record.release()
            }
        }, "volla-mic").apply { start() }
        return true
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

        @SuppressLint("MissingPermission") // checked in start()
        private fun microphone(): AudioRecord {
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            return AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                // a full second of headroom: a busy UI thread or GC pause never drops audio
                maxOf(minBuf, SAMPLE_RATE * 2),
            )
        }
    }
}
