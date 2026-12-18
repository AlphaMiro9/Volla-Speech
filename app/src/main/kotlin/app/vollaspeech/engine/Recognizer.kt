package app.vollaspeech.engine

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * One microphone, one recognition session at a time: wires [MicRecorder] to the Rust session and publishes [State].
 *
 * Recording starts in the same frame as [start]: the session buffers audio while its model loads, so the first words
 * are never lost and the user never waits.
 */
class Recognizer(private val context: Context) {

    enum class Phase { Idle, Listening, Finishing, Done, Error }

    data class State(
        val phase: Phase = Phase.Idle,
        val transcript: Transcript = Transcript.Empty,
        val error: String? = null,
    )

    /** When a session ends by itself. */
    data class Endpointing(
        /** Silence after a finished sentence that ends the session (ms). */
        val afterSentenceMs: Long,
        /** Silence after any speech that ends the session (ms). */
        val afterSpeechMs: Long,
        /** No speech at all for this long ends the session (ms). */
        val noSpeechMs: Long,
    ) {
        companion object {
            /** Apps asking for one utterance (RecognizerIntent, SpeechRecognizer). */
            val Utterance = Endpointing(afterSentenceMs = 900, afterSpeechMs = 2_200, noSpeechMs = 7_000)
            /** The voice keyboard: dictation until the user stops, but not forever. */
            val Dictation = Endpointing(afterSentenceMs = Long.MAX_VALUE, afterSpeechMs = 20_000, noSpeechMs = 20_000)
        }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _level = MutableStateFlow(0f)

    /** Input level 0..1, updated every 40 ms while listening: apart from [state], so only what shows it follows. */
    val level: StateFlow<Float> = _level.asStateFlow()

    private val handle = AtomicLong(0)

    // guards the handle between the audio thread (push/poll) and its release on another thread
    private val lock = Any()
    @Volatile private var mic: MicRecorder? = null

    @Volatile private var endpointing: Endpointing? = null
    @Volatile private var onEndpoint: (() -> Unit)? = null
    private var startedAt = 0L
    private var lastVoiceAt = 0L
    private var speechSeen = false
    private var endpointFired = false

    val isActive: Boolean get() = handle.get() != 0L

    /**
     * Starts listening with [config] (from [app.vollaspeech.models.ModelRepository.engineConfig]).
     * [onEndpoint] is called (on the audio thread) once when [endpointing] decides the speaker has finished.
     * Returns false if the microphone cannot be used: [State.error] is [PERMISSION] when the permission is missing.
     */
    fun start(config: String, endpointing: Endpointing? = null, onEndpoint: (() -> Unit)? = null): Boolean {
        if (isActive) return true
        val h = NativeEngine.nativeStart(config)
        if (h == 0L) return false
        handle.set(h)
        this.endpointing = endpointing
        this.onEndpoint = onEndpoint
        startedAt = SystemClock.elapsedRealtime()
        lastVoiceAt = startedAt
        speechSeen = false
        endpointFired = false
        _state.value = State(phase = Phase.Listening)
        val m = MicRecorder(::onAudio) { e -> fail(e.message ?: "microphone error") }
        mic = m
        if (!m.start(context)) {
            mic = null
            release().takeIf { it != 0L }?.let(NativeEngine::nativeCancel)
            // the recorder reported any other reason itself
            _state.update { if (it.phase == Phase.Error) it else State(phase = Phase.Error, error = PERMISSION) }
            return false
        }
        return true
    }

    /** Audio thread: push, poll, endpoint. */
    private fun onAudio(pcm: ShortArray, n: Int) {
        var level = 0f
        val json = synchronized(lock) {
            val h = handle.get()
            if (h == 0L) return
            level = NativeEngine.nativePush(h, pcm, n)
            NativeEngine.nativePoll(h)
        }
        val now = SystemClock.elapsedRealtime()
        if (level > VOICE_LEVEL) {
            lastVoiceAt = now
            speechSeen = true
        }
        if (json.isNotEmpty()) {
            val t = Transcript.parse(json).let { if (pace != TextPace.Settled) it.unsettled() else it }
            if (t.error != null) return fail(t.error)
            _state.update { it.copy(transcript = t) }
        }
        _level.value = level
        checkEndpoint(now)
    }

    private fun checkEndpoint(now: Long) {
        val e = endpointing ?: return
        if (endpointFired) return
        val t = _state.value.transcript
        val silence = now - lastVoiceAt
        val sentenceDone = t.committed.isNotEmpty() && t.open.isEmpty() && t.pending.isEmpty()
        val end = (speechSeen && sentenceDone && silence >= e.afterSentenceMs) ||
            (speechSeen && silence >= e.afterSpeechMs) ||
            (!speechSeen && now - startedAt >= e.noSpeechMs)
        if (end) {
            endpointFired = true
            onEndpoint?.invoke()
        }
    }

    /** Stops the microphone, decodes what is left and returns the final transcript. */
    suspend fun stop(): Transcript = withContext(Dispatchers.Default) {
        mic?.stop()
        mic = null
        val h = release()
        if (h == 0L) return@withContext _state.value.transcript
        _state.update { it.copy(phase = Phase.Finishing) }
        _level.value = 0f
        val t = Transcript.parse(NativeEngine.nativeFinish(h))
        _state.update {
            if (t.error != null) it.copy(phase = Phase.Error, error = t.error, transcript = t)
            else it.copy(phase = Phase.Done, transcript = t)
        }
        t
    }

    /** Stops without a result. */
    fun cancel() {
        mic?.stop()
        mic = null
        release().takeIf { it != 0L }?.let(NativeEngine::nativeCancel)
        _state.value = State()
        _level.value = 0f
    }

    /** Back to idle after a finished session (keeps nothing). */
    fun reset() {
        if (!isActive) _state.value = State()
    }

    /** Takes the handle away from the audio thread; the caller releases it natively. */
    private fun release(): Long = synchronized(lock) { handle.getAndSet(0) }

    /** Audio thread, or [start]: ends the session, microphone included. */
    private fun fail(message: String) {
        mic?.stop()
        mic = null
        release().takeIf { it != 0L }?.let(NativeEngine::nativeCancel)
        _state.update { it.copy(phase = Phase.Error, error = message) }
        _level.value = 0f
    }

    companion object {
        const val PERMISSION = "permission"

        /** Temporary, for comparing: when words show ([app.vollaspeech.settings.Settings.textPace]). */
        @Volatile var pace = TextPace.Settled
        private const val VOICE_LEVEL = 0.32f
    }
}
