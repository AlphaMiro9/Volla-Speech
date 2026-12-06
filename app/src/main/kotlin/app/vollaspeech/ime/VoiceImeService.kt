package app.vollaspeech.ime

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.vollaspeech.engine.Recognizer
import app.vollaspeech.engine.Transcript
import app.vollaspeech.models.ModelRepository
import app.vollaspeech.ui.main.MainActivity
import app.vollaspeech.ui.theme.VollaTheme
import app.vollaspeech.ui.voice.LanguageChoice
import app.vollaspeech.vollaApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The voice keyboard. A keyboard's microphone key switches to it; it starts listening at once, writes the words into
 * the text field live (as composing text) and commits them when you stop. The keyboard key switches straight back.
 */
class VoiceImeService : InputMethodService(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    private lateinit var recognizer: Recognizer
    private var session: Job? = null
    /** Separator to put before the dictated text (a space after a word already in the field). */
    private var prefix = ""
    private var needsSetup by mutableStateOf(false)

    override fun onCreate() {
        super.onCreate()
        savedState.performAttach()
        savedState.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        recognizer = Recognizer(this)
        vollaApp.prewarm()
    }

    override fun onCreateInputView(): View {
        window.window?.decorView?.let { root ->
            root.setViewTreeLifecycleOwner(this)
            root.setViewTreeViewModelStoreOwner(this)
            root.setViewTreeSavedStateRegistryOwner(this)
        }
        return ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@VoiceImeService)
            setViewTreeViewModelStoreOwner(this@VoiceImeService)
            setViewTreeSavedStateRegistryOwner(this@VoiceImeService)
            setContent {
                VollaTheme {
                    val app = vollaApp
                    val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = null)
                    val installed by app.models.installed.collectAsStateWithLifecycle()
                    val langs = installed.flatMap { it.languages }.distinct()
                    val choice = settings?.let { s ->
                        LanguageChoice(
                            options = langs,
                            selected = if (s.autoDetect) null else ModelRepository.matchLanguage(s.fixedLanguage, langs),
                            onSelect = ::chooseLanguage,
                        )
                    }
                    VoiceKeyboard(
                        recognizer = recognizer,
                        needsSetup = needsSetup,
                        onOrb = { haptic(this); toggle() },
                        onKeyboard = { haptic(this); switchBack() },
                        onBackspace = { haptic(this); backspace() },
                        onEnter = { haptic(this); enter() },
                        languageChoice = choice,
                        onSetup = ::openSetup,
                    )
                }
            }
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        if (!restarting) startListening()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        // keep what is already in the field; drop the rest of the session
        session?.cancel()
        if (recognizer.isActive) {
            recognizer.cancel()
            currentInputConnection?.finishComposingText()
        }
        recognizer.reset()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        recognizer.cancel()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
        super.onDestroy()
    }

    // ---- dictation ---------------------------------------------------------------------------------------------

    private fun startListening() {
        if (recognizer.isActive) return
        val app = vollaApp
        lifecycleScope.launch {
            val config = app.models.engineConfig(app.settings.current())
            val granted = ContextCompat.checkSelfPermission(this@VoiceImeService, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            needsSetup = config == null || !granted
            if (needsSetup || config == null) return@launch
            prefix = separatorBeforeCursor()
            if (!recognizer.start(config, Recognizer.Endpointing.Dictation) { lifecycleScope.launch { finishAndCommit() } }) {
                needsSetup = true
                return@launch
            }
            session = launch {
                recognizer.state.collect { s ->
                    if (s.phase == Recognizer.Phase.Listening) showComposing(s.transcript)
                }
            }
        }
    }

    private fun showComposing(t: Transcript) {
        val text = t.text
        if (text.isNotEmpty()) currentInputConnection?.setComposingText(prefix + text, 1)
    }

    /** Stops the session and commits its final text (formatted with punctuation and paragraphs). */
    private suspend fun finishAndCommit() {
        if (!recognizer.isActive) return
        session?.cancel()
        val t = recognizer.stop()
        val ic = currentInputConnection ?: return
        if (t.text.isNotEmpty()) {
            ic.commitText(prefix + t.text, 1)
            vollaApp.settings.rememberLanguage(t.lang)
        } else {
            ic.finishComposingText()
        }
    }

    private fun toggle() {
        lifecycleScope.launch {
            if (recognizer.isActive) finishAndCommit() else startListening()
        }
    }

    private fun commitAndThen(action: () -> Unit) {
        lifecycleScope.launch {
            finishAndCommit()
            action()
        }
    }

    private fun backspace() = commitAndThen {
        val ic = currentInputConnection ?: return@commitAndThen
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) ic.commitText("", 1)
        else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
        }
    }

    private fun enter() = commitAndThen {
        val info = currentInputEditorInfo
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = info != null && info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED && !noEnterAction) {
            currentInputConnection?.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    /** Applies the picked language (null: detect automatically); a running session restarts with it. */
    private fun chooseLanguage(code: String?) {
        lifecycleScope.launch {
            if (code == null) vollaApp.settings.useAutoDetect() else vollaApp.settings.selectLanguage(code)
            if (recognizer.isActive) {
                finishAndCommit()
                startListening()
            }
        }
    }

    /** Back to the keyboard the user came from. */
    private fun switchBack() = commitAndThen {
        if (!switchToPreviousInputMethod()) {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        }
    }

    private fun separatorBeforeCursor(): String {
        val before = currentInputConnection?.getTextBeforeCursor(1, 0)
        return if (before.isNullOrEmpty() || before.last().isWhitespace()) "" else " "
    }

    private fun openSetup() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun haptic(v: View) {
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }
}
