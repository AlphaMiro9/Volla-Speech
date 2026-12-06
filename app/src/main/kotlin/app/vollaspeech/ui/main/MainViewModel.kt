package app.vollaspeech.ui.main

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.provider.Settings as AndroidSettings
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.vollaspeech.engine.Recognizer
import app.vollaspeech.models.Catalog
import app.vollaspeech.models.InstalledPack
import app.vollaspeech.models.PackState
import app.vollaspeech.settings.Settings
import app.vollaspeech.vollaApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

data class SetupStatus(
    val micGranted: Boolean = false,
    val keyboardEnabled: Boolean = false,
    val defaultRecognizer: Boolean = false,
)

data class HomeState(
    val settings: Settings = Settings(),
    val packs: List<Pair<Catalog.Pack, PackState>> = emptyList(),
    val installed: List<InstalledPack> = emptyList(),
    val setup: SetupStatus = SetupStatus(),
    val suggestedPack: String? = null,
) {
    val installedLanguages: List<String> get() = installed.flatMap { it.languages }.distinct()
    val ready: Boolean get() = setup.micGranted && installed.isNotEmpty()
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.vollaApp
    private val setup = MutableStateFlow(SetupStatus())
    val recognizer = Recognizer(application)

    private val deviceLanguage = Locale.getDefault().language
    private val suggested = Catalog.suggestedFor(deviceLanguage)?.id

    val state: StateFlow<HomeState> = combine(
        app.settings.settings,
        app.models.states,
        app.models.installed,
        setup,
    ) { settings, states, installed, setup ->
        val ordered = Catalog.packs.sortedByDescending { it.id == suggested }
        HomeState(
            settings = settings,
            packs = ordered.map { it to (states[it.id] ?: PackState.Available) },
            installed = installed,
            setup = setup,
            suggestedPack = suggested,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    /** Re-reads what the system knows (permission, enabled keyboard, default recognizer); call on resume. */
    fun refreshSetup() {
        val ctx = getApplication<Application>()
        val imm = ctx.getSystemService(InputMethodManager::class.java)
        val recognizerSetting = runCatching {
            AndroidSettings.Secure.getString(ctx.contentResolver, "voice_recognition_service")
        }.getOrNull().orEmpty()
        setup.value = SetupStatus(
            micGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
            keyboardEnabled = imm?.enabledInputMethodList?.any { it.packageName == ctx.packageName } == true,
            defaultRecognizer = recognizerSetting.startsWith(ctx.packageName + "/"),
        )
        app.prewarm()
    }

    fun download(id: String) = app.models.download(id)
    fun cancelDownload(id: String) = app.models.cancel(id)
    fun delete(id: String) = viewModelScope.launch { app.models.delete(id) }

    fun setAutoDetect(v: Boolean) = viewModelScope.launch { app.settings.setAutoDetect(v) }
    fun toggleAutoLanguage(code: String) = viewModelScope.launch {
        app.settings.toggleAutoLanguage(code, state.value.installedLanguages)
    }
    fun setFixedLanguage(code: String) = viewModelScope.launch { app.settings.setFixedLanguage(code) }
    fun setHighAccuracy(v: Boolean) = viewModelScope.launch { app.settings.setHighAccuracy(v) }
    fun setBatterySaver(v: Boolean) = viewModelScope.launch { app.settings.setBatterySaver(v) }

    /** The try-it-out orb: start, or stop and keep the result on screen. */
    fun toggleTest() = viewModelScope.launch {
        if (recognizer.isActive) {
            val t = recognizer.stop()
            app.settings.rememberLanguage(t.lang)
        } else {
            val cfg = app.models.engineConfig(app.settings.current()) ?: return@launch
            recognizer.start(cfg, Recognizer.Endpointing.Dictation) { viewModelScope.launch { recognizer.stop() } }
        }
    }

    override fun onCleared() {
        recognizer.cancel()
    }
}
