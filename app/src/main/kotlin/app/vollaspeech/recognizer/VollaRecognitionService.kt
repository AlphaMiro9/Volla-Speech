package app.vollaspeech.recognizer

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import app.vollaspeech.engine.Recognizer
import app.vollaspeech.models.Catalog
import app.vollaspeech.vollaApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The system speech recognizer (`SpeechRecognizer`), fully offline. Apps that use the platform API get Volla Speech
 * once it is chosen as the device's voice input.
 */
class VollaRecognitionService : RecognitionService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var recognizer: Recognizer
    private var callback: Callback? = null
    /** The running session: starting it, then reporting its level and text to its caller. */
    private var watch: Job? = null

    override fun onCreate() {
        super.onCreate()
        recognizer = Recognizer(this)
        vollaApp.prewarm()
    }

    override fun onStartListening(intent: Intent, listener: Callback) {
        if (recognizer.isActive) {
            listener.error(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
            return
        }
        callback = listener
        val partial = intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        watch?.cancel()
        watch = scope.launch session@{
            val app = vollaApp
            val requested = intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)
            // a language that is not downloaded is reported as such, never swapped for another one
            val config = if (app.models.missingLanguage(requested) != null) null else app.models.engineConfig(app.settings.current(), requested)
            if (config == null) {
                listener.error(if (Build.VERSION.SDK_INT >= 31) SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE else SpeechRecognizer.ERROR_CLIENT)
                return@session
            }
            if (!recognizer.start(config, Recognizer.Endpointing.Utterance) { scope.launch { finish() } }) {
                val permission = recognizer.state.value.error == Recognizer.PERMISSION
                listener.error(if (permission) SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS else SpeechRecognizer.ERROR_AUDIO)
                return@session
            }
            listener.readyForSpeech(Bundle())
            launch {
                val failed = recognizer.state.first { it.phase == Recognizer.Phase.Error }
                callback = null
                val noSound = failed.error == Recognizer.NO_SOUND
                listener.error(if (noSound) SpeechRecognizer.ERROR_AUDIO else SpeechRecognizer.ERROR_CLIENT)
                this@session.cancel()
            }
            var began = false
            launch {
                recognizer.level.collect { level ->
                    // the platform's RMS scale is roughly -2..10 dB
                    listener.rmsChanged(-2f + 12f * level)
                    if (!began && level > 0.32f) {
                        began = true
                        listener.beginningOfSpeech()
                    }
                }
            }
            if (partial) {
                launch {
                    recognizer.state.map { it.transcript.text }.distinctUntilChanged().collect { text ->
                        if (text.isNotEmpty() && recognizer.isActive) listener.partialResults(results(text))
                    }
                }
            }
        }
    }

    /** Android 13+: an app asks to download the model for its language (e.g. after ERROR_LANGUAGE_UNAVAILABLE). */
    override fun onTriggerModelDownload(recognizerIntent: Intent) {
        val tag = recognizerIntent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE) ?: return
        Catalog.suggestedFor(tag)?.let { vollaApp.models.download(it.id) }
    }

    override fun onStopListening(listener: Callback) {
        scope.launch { finish() }
    }

    override fun onCancel(listener: Callback) {
        watch?.cancel()
        recognizer.cancel()
        callback = null
    }

    private suspend fun finish() {
        val cb = callback ?: return
        callback = null
        watch?.cancel()
        cb.endOfSpeech()
        val t = recognizer.stop()
        val text = t.text.trim()
        if (text.isEmpty()) {
            cb.error(SpeechRecognizer.ERROR_NO_MATCH)
        } else {
            vollaApp.settings.rememberLanguage(t.lang)
            cb.results(results(text))
        }
    }

    private fun results(text: String) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
        putFloatArray(SpeechRecognizer.CONFIDENCE_SCORES, floatArrayOf(1f))
    }

    override fun onDestroy() {
        recognizer.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
