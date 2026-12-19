package app.vollaspeech.transcribe

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.vollaspeech.engine.NativeEngine
import app.vollaspeech.models.InstalledPack
import app.vollaspeech.models.ModelRepository
import app.vollaspeech.vollaApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One file on its way to text. */
data class TranscribeState(
    val uri: Uri,
    val name: String = "",
    val isVideo: Boolean = false,
    val result: RecordingText = RecordingText(),
    /** 0..1; null while unknown. */
    val progress: Float? = null,
    val phase: Phase = Phase.Working,
    /** The language picked for this file; null detects it. */
    val language: String? = null,
) {
    enum class Phase { Working, Done, NoLanguage, NoAudio, Failed }
}

class TranscribeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.vollaApp
    private var job: Job? = null

    private val _state = MutableStateFlow<TranscribeState?>(null)
    /** Null until a file is chosen. */
    val state: StateFlow<TranscribeState?> = _state.asStateFlow()

    val installed: StateFlow<List<InstalledPack>> = app.models.installed

    /** Starts with a file, in the language set for dictation. */
    fun open(uri: Uri) {
        restart {
            val settings = app.settings.current()
            val language = if (settings.autoDetect) null else ModelRepository.matchLanguage(settings.fixedLanguage, app.models.installedLanguages())
            _state.value = TranscribeState(uri, name = nameOf(uri), language = language)
        }
    }

    /** Once more from the start, in another language; null detects it. */
    fun setLanguage(code: String?) = restart {
        _state.update { it?.copy(result = RecordingText(), progress = null, phase = TranscribeState.Phase.Working, language = code) }
    }

    private fun restart(prepare: suspend () -> Unit) {
        val last = job
        job = viewModelScope.launch {
            last?.cancelAndJoin()
            prepare()
            val s = _state.value ?: return@launch
            val end = try {
                withContext(Dispatchers.IO) { transcribe(s) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: NoAudioException) {
                Log.w(TAG, "no audio", e)
                TranscribeState.Phase.NoAudio
            } catch (e: Exception) { // whatever the file's app or a codec throws
                Log.w(TAG, "recording failed", e)
                TranscribeState.Phase.Failed
            }
            _state.update { it?.copy(phase = end) }
        }
    }

    private suspend fun transcribe(s: TranscribeState): TranscribeState.Phase {
        val settings = app.settings.current().let { if (s.language == null) it.copy(autoDetect = true) else it }
        val config = app.models.engineConfig(settings, s.language) ?: return TranscribeState.Phase.NoLanguage
        val running = currentCoroutineContext()
        AudioDecoder(app, s.uri).use { file ->
            _state.update { it?.copy(isVideo = file.isVideo) }
            val session = NativeEngine.nativeFileStart(config)
            try {
                /** Shows what is new; true at the end. */
                fun take(waitMs: Int): Boolean {
                    val json = NativeEngine.nativeFileNext(session, waitMs)
                    if (json.isEmpty()) return false
                    val piece = Piece.parse(json)
                    if (piece.error != null) error(piece.error)
                    _state.update {
                        it?.copy(
                            result = it.result + piece,
                            progress = if (file.durationMs > 0 && !piece.done) (piece.position.toFloat() / file.durationMs).coerceIn(0f, 1f) else it.progress,
                        )
                    }
                    return piece.done
                }
                file.decode { pcm, n, rate, channels ->
                    running.ensureActive()
                    NativeEngine.nativeFilePush(session, pcm, n, rate, channels)
                    take(0)
                }
                NativeEngine.nativeFileEnd(session)
                while (!take(WAIT_MS)) running.ensureActive()
            } finally {
                NativeEngine.nativeFileRelease(session)
            }
        }
        return TranscribeState.Phase.Done
    }

    private suspend fun nameOf(uri: Uri): String = withContext(Dispatchers.IO) {
        runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull().orEmpty()
    }

    /** Writes the subtitles to a file the user has chosen; [onDone] says whether it worked. */
    fun saveSubtitles(to: Uri, onDone: (Boolean) -> Unit) = viewModelScope.launch {
        val srt = _state.value?.result?.toSrt() ?: return@launch
        onDone(
            withContext(Dispatchers.IO) {
                runCatching { app.contentResolver.openOutputStream(to, "wt")!!.use { it.write(srt.toByteArray()) } }.isSuccess
            },
        )
    }

    private companion object {
        const val TAG = "Transcribe"
        const val WAIT_MS = 250
    }
}
