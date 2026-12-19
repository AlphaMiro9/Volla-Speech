package app.vollaspeech.ui.main

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.vollaspeech.engine.Recognizer
import app.vollaspeech.models.Catalog
import app.vollaspeech.models.InstalledPack
import app.vollaspeech.models.ModelRepository
import app.vollaspeech.models.PackState
import app.vollaspeech.settings.Settings
import app.vollaspeech.tile.QuickTile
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
    /** Volla Speech is the keyboard in use. */
    val keyboardDefault: Boolean = false,
    val defaultRecognizer: Boolean = false,
    val tileAdded: Boolean = false,
    val captionsTileAdded: Boolean = false,
    /** Setup hints the user skipped or hid. */
    val dismissed: Set<String> = emptySet(),
)

/** The guided first-run steps, in order. */
enum class SetupStep { Mic, Language, Keyboard }

/** Optional extras offered once the guided steps are done. */
enum class Extra { Keyboard, Recognizer, Tile, Captions }

/** One row of the language list: a language and the pack that brings it. */
data class LanguageRow(
    val code: String,
    val pack: Catalog.Pack,
    val state: PackState,
    val installed: Boolean,
    val selected: Boolean,
)

data class HomeState(
    val settings: Settings = Settings(),
    val languages: List<LanguageRow> = emptyList(),
    val installed: List<InstalledPack> = emptyList(),
    val setup: SetupStatus = SetupStatus(),
    /** The pack suggested for the phone's language, and its download state. */
    val suggested: Catalog.Pack = Catalog.packs.first(),
    val suggestedState: PackState = PackState.Available,
    val tileSupported: Boolean = false,
    /** False until the first real state arrives: nothing setup-related is drawn before. */
    val loaded: Boolean = false,
) {
    val installedLanguages: List<String> get() = installed.flatMap { it.languages }.distinct()
    val ready: Boolean get() = setup.micGranted && installed.isNotEmpty()
    /** The language every session uses when detection is off. */
    val fixedLanguage: String? get() = if (settings.autoDetect) null else ModelRepository.matchLanguage(settings.fixedLanguage, installedLanguages)

    /** Switched on and chosen as the keyboard in use. */
    val keyboardReady: Boolean get() = setup.keyboardEnabled && setup.keyboardDefault

    /** Whether an extra is already set up (the settings page lists all of them). */
    fun isDone(extra: Extra): Boolean = when (extra) {
        Extra.Keyboard -> keyboardReady
        Extra.Recognizer -> setup.defaultRecognizer
        Extra.Tile -> setup.tileAdded
        Extra.Captions -> setup.captionsTileAdded
    }

    /** The guided step to show, or null once the essentials are done or skipped. */
    val guidedStep: SetupStep? get() = when {
        !setup.micGranted -> SetupStep.Mic
        installed.isEmpty() -> SetupStep.Language
        !keyboardReady && SKIPPED_KEYBOARD !in setup.dismissed && Extra.Keyboard.name !in setup.dismissed -> SetupStep.Keyboard
        else -> null
    }

    /** Extras still open: done or hidden ones drop out. Live subtitles are offered on the recordings page instead. */
    val extras: List<Extra> get() = buildList {
        if (!keyboardReady) add(Extra.Keyboard)
        if (!setup.defaultRecognizer) add(Extra.Recognizer)
        if (tileSupported && !setup.tileAdded) add(Extra.Tile)
    }.filter { it.name !in setup.dismissed }

    companion object {
        const val SKIPPED_KEYBOARD = "skipped_keyboard"
    }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.vollaApp
    private val setup = MutableStateFlow(SetupStatus())
    val recognizer = Recognizer(application)

    private val deviceLanguage = Catalog.baseLanguage(Locale.getDefault().language)
    private val prefs = application.getSharedPreferences("setup", Application.MODE_PRIVATE)

    init {
        setup.value = readSetup()
        // the keyboard step is offered in one run of the app only, not again on every start
        if (setup.value.keyboardEnabled || prefs.getBoolean(KEYBOARD_STEP_SHOWN, false)) dismiss(HomeState.SKIPPED_KEYBOARD)
        finishKeyboardStep()
    }

    val state: StateFlow<HomeState> = combine(
        app.settings.settings,
        app.models.states,
        app.models.installed,
        setup,
        Catalog.all,
    ) { settings, states, installed, setup, packs ->
        val suggested = Catalog.suggestedFor(deviceLanguage) ?: packs.first()
        val installedBases = installed.flatMap { it.languages }.map { it.substringBefore('-').substringBefore('_') }.toSet()
        val fixed = settings.fixedLanguage.takeIf { !settings.autoDetect && it in installedBases }
        val rows = packs.flatMap { p -> p.languages.map { it to p } }
            .groupBy({ it.first }, { it.second })
            .map { (code, options) ->
                // English is in several packs: show the one that is installed or loading, else the first
                val pack = options.firstOrNull { states[it.id] !is PackState.Available && states[it.id] != null } ?: options.first()
                LanguageRow(
                    code = code,
                    pack = pack,
                    state = states[pack.id] ?: PackState.Available,
                    installed = code in installedBases,
                    selected = code == fixed,
                )
            }
        HomeState(
            settings = settings,
            languages = rows,
            installed = installed,
            setup = setup,
            suggested = suggested,
            suggestedState = states[suggested.id] ?: PackState.Available,
            tileSupported = Build.VERSION.SDK_INT >= 33,
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    /** Re-reads what the system knows (permission, enabled keyboard, default recognizer, tile); call on resume. */
    fun refreshSetup() {
        setup.value = readSetup()
        finishKeyboardStep()
        app.prewarm()
    }

    /** As last read from the system, without waiting for [state]. */
    val keyboardEnabled: Boolean get() = setup.value.keyboardEnabled

    /** The guided keyboard step was on screen: the next start goes straight to the home page. */
    fun keyboardStepShown() = prefs.edit { putBoolean(KEYBOARD_STEP_SHOWN, true) }

    /** Once chosen, the step stays done, also while the user is back on another keyboard. */
    private fun finishKeyboardStep() {
        val s = setup.value
        if (s.keyboardEnabled && s.keyboardDefault && HomeState.SKIPPED_KEYBOARD !in s.dismissed) dismiss(HomeState.SKIPPED_KEYBOARD)
    }

    private fun readSetup(): SetupStatus {
        val ctx = getApplication<Application>()
        val imm = ctx.getSystemService(InputMethodManager::class.java)
        val recognizerSetting = runCatching {
            AndroidSettings.Secure.getString(ctx.contentResolver, "voice_recognition_service")
        }.getOrNull().orEmpty()
        return SetupStatus(
            micGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
            keyboardEnabled = imm?.enabledInputMethodList?.any { it.packageName == ctx.packageName } == true,
            keyboardDefault = runCatching {
                AndroidSettings.Secure.getString(ctx.contentResolver, AndroidSettings.Secure.DEFAULT_INPUT_METHOD)
            }.getOrNull().orEmpty().startsWith(ctx.packageName + "/"),
            defaultRecognizer = recognizerSetting.startsWith(ctx.packageName + "/"),
            tileAdded = QuickTile.Dictation.isAdded(ctx),
            captionsTileAdded = QuickTile.Captions.isAdded(ctx),
            dismissed = prefs.getStringSet("dismissed", null).orEmpty().toSet(),
        )
    }

    /** Hides a setup hint for good (an extra, or the keyboard step when skipped). */
    fun dismiss(key: String) {
        val next = setup.value.dismissed + key
        prefs.edit { putStringSet("dismissed", next) }
        setup.value = setup.value.copy(dismissed = next)
    }

    /** The device language first, then by name. */
    fun sortKey(row: LanguageRow, name: String): String = (if (row.code == deviceLanguage) "0" else "1") + name

    fun download(id: String) = app.models.download(id)
    fun cancelDownload(id: String) = app.models.cancel(id)
    fun delete(id: String) = viewModelScope.launch { app.models.delete(id) }

    fun selectLanguage(code: String) = viewModelScope.launch { app.settings.selectLanguage(code) }
    fun useAutoDetect() = viewModelScope.launch { app.settings.useAutoDetect() }

    val updateStatus = app.updater.status
    val lastUpdateCheck = app.updater.lastCheck
    val appRelease = app.updater.appRelease

    fun checkUpdates() = viewModelScope.launch { app.updater.check(manual = true) }
    fun checkUpdatesIfDue() = viewModelScope.launch { app.updater.checkIfDue() }
    fun setUpdateInterval(days: Int) = viewModelScope.launch { app.settings.setUpdateInterval(days) }
    fun setEmojiKey(v: Boolean) = viewModelScope.launch { app.settings.setEmojiKey(v) }
    fun addWord(word: String) = viewModelScope.launch { app.settings.addWord(word) }
    fun removeWord(word: String) = viewModelScope.launch { app.settings.removeWord(word) }
    fun setUpdateOnMobile(v: Boolean) = viewModelScope.launch { app.settings.setUpdateOnMobile(v) }

    /** A new language was picked while trying it out: go on in that language. */
    fun restartTest() = viewModelScope.launch {
        if (recognizer.isActive) {
            recognizer.cancel()
            val cfg = app.models.engineConfig(app.settings.current()) ?: return@launch
            recognizer.start(cfg, Recognizer.Endpointing.Dictation) { viewModelScope.launch { recognizer.stop() } }
        }
    }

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

    private companion object {
        const val KEYBOARD_STEP_SHOWN = "keyboard_step_shown"
    }
}
