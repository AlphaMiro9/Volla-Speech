package app.vollaspeech.ime

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.icu.util.ULocale
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.vollaspeech.engine.Recognizer
import app.vollaspeech.engine.Transcript
import app.vollaspeech.models.Catalog
import app.vollaspeech.settings.Settings
import app.vollaspeech.ui.main.MainActivity
import app.vollaspeech.ui.theme.VollaTheme
import app.vollaspeech.ui.voice.rememberLanguageChoice
import app.vollaspeech.vollaApp
import java.text.BreakIterator
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * The voice keyboard. A keyboard's microphone key switches to it; it starts listening at once, writes the words into
 * the text field live (as composing text) and commits them when you stop. The keyboard key switches straight back.
 *
 * Editing keys (delete, enter) commit what was said so far, act, and keep listening.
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

    /** Every action on the text field, in order: finishing a session takes a moment and must not be overtaken. */
    private val edits = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    /** An edit gesture interrupted dictation: listen again when it ends. */
    private var resumeAfterEdit = false
    /** Swipe-to-select on the delete key: the cursor and the text before it when the swipe began. */
    private var selectAnchor = -1
    private var selectBefore = ""
    /** The emoji picker is in place of the voice panel; dictation waits until it closes. */
    private var emojiOpen by mutableStateOf(false)
    /** Android 13+: the back gesture closes the emoji picker before the keyboard. */
    private val closeEmojiOnBack = if (Build.VERSION.SDK_INT >= 33) OnBackInvokedCallback { closeEmoji() } else null
    /** When listening began (uptime). */
    private var listeningSince = 0L

    override fun onCreate() {
        super.onCreate()
        savedState.performAttach()
        savedState.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        recognizer = Recognizer(this)
        lifecycleScope.launch { for (e in edits) e() }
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
                    val settings by vollaApp.settings.settings.collectAsStateWithLifecycle(Settings())
                    VoiceKeyboard(
                        recognizer = recognizer,
                        needsSetup = needsSetup,
                        emojiOpen = emojiOpen,
                        emojiKey = settings.emojiKey,
                        languageChoice = rememberLanguageChoice(onChanged = ::restartIfListening),
                        actions = KeyboardActions(
                            orb = { haptic(this); edit { if (recognizer.isActive) finishAndCommit() else startListening() } },
                            keyboard = { haptic(this); edit { finishAndCommit(); switchBack() } },
                            editStart = ::editStart,
                            editEnd = ::editEnd,
                            deleteOne = { edit(::deleteOne) },
                            select = { steps -> edit { select(steps) } },
                            selectEnd = { delete -> edit { selectEnd(delete) } },
                            enter = { haptic(this); editStart(); edit(::enter); editEnd() },
                            emojiOpen = ::openEmoji,
                            emojiClose = { haptic(this); closeEmoji() },
                            emoji = { e -> haptic(this); edit { insertEmoji(e) } },
                            setup = ::openSetup,
                        ),
                    )
                }
            }
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        if (!restarting) edit { startListening() }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        // keep what is already in the field; drop the rest of the session
        session?.cancel()
        if (recognizer.isActive) {
            recognizer.cancel()
            currentInputConnection?.finishComposingText()
        }
        recognizer.reset()
        resumeAfterEdit = false
        hideEmoji()
        // also called from super.onDestroy(): the lifecycle may already be past this point
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
        super.onFinishInputView(finishingInput)
    }

    // back without the gesture API (Android 12 and older, hardware keys)
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (keyCode == KeyEvent.KEYCODE_BACK && emojiOpen) true else super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK || !emojiOpen) return super.onKeyUp(keyCode, event)
        closeEmoji()
        return true
    }

    /** Text selected in the app while dictating: leave it alone, the next words would replace it. */
    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (newSelStart == newSelEnd || recognizer.state.value.phase != Recognizer.Phase.Listening) return
        // fields that select their whole text when they get the focus (address bars) are meant to be overwritten
        if (SystemClock.uptimeMillis() - listeningSince < SELECT_GRACE_MS) return
        // a late report of a selection that is already gone (swipe on delete)
        if (currentInputConnection?.getSelectedText(0).isNullOrEmpty()) return
        pauseForSelection()
    }

    override fun onDestroy() {
        recognizer.cancel()
        edits.close()
        // super finishes the input view first (see onFinishInputView), only then is the lifecycle over
        super.onDestroy()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
    }

    // ---- dictation ---------------------------------------------------------------------------------------------

    private fun edit(action: suspend () -> Unit) {
        edits.trySend(action)
    }

    private suspend fun startListening() {
        if (recognizer.isActive) return
        val app = vollaApp
        val config = app.models.engineConfig(app.settings.current())
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        needsSetup = config == null || !granted
        if (needsSetup || config == null) return
        prefix = separatorBeforeCursor()
        if (!recognizer.start(config, Recognizer.Endpointing.Dictation) { edit { finishAndCommit() } }) {
            needsSetup = true
            return
        }
        listeningSince = SystemClock.uptimeMillis()
        session?.cancel()
        session = lifecycleScope.launch {
            recognizer.state.collect { s ->
                if (s.phase == Recognizer.Phase.Listening) showComposing(s.transcript)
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

    /**
     * Ends the session with the words as they are in the field: committing the final text would move the cursor and
     * drop the selection. The orb starts again, and what is said then replaces the selected text.
     */
    private fun pauseForSelection() {
        session?.cancel() // at once: no more words from here on
        edit {
            if (!recognizer.isActive) return@edit
            session?.cancel()
            val lang = recognizer.state.value.transcript.lang
            recognizer.cancel()
            currentInputConnection?.finishComposingText()
            vollaApp.settings.rememberLanguage(lang)
        }
    }

    /** A new language was picked: a running session continues in it. */
    private fun restartIfListening() = edit {
        if (recognizer.isActive) {
            finishAndCommit()
            startListening()
        }
    }

    // ---- editing keys ------------------------------------------------------------------------------------------

    private fun editStart() = edit {
        if (recognizer.isActive) {
            resumeAfterEdit = true
            finishAndCommit()
        }
    }

    private fun editEnd() = edit {
        // editing inside the emoji picker: goes on when the picker closes
        if (resumeAfterEdit && !emojiOpen) {
            resumeAfterEdit = false
            startListening()
        }
    }

    private fun openEmoji() {
        if (emojiOpen) return
        emojiOpen = true
        editStart()
        if (Build.VERSION.SDK_INT >= 33 && closeEmojiOnBack != null) {
            window.window?.onBackInvokedDispatcher
                ?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, closeEmojiOnBack)
        }
    }

    private fun closeEmoji() {
        if (!emojiOpen) return
        hideEmoji()
        editEnd()
    }

    private fun hideEmoji() {
        if (!emojiOpen) return
        emojiOpen = false
        if (Build.VERSION.SDK_INT >= 33 && closeEmojiOnBack != null) {
            window.window?.onBackInvokedDispatcher?.unregisterOnBackInvokedCallback(closeEmojiOnBack)
        }
    }

    private fun insertEmoji(emoji: String) {
        currentInputConnection?.commitText(emoji, 1)
        lifecycleScope.launch { vollaApp.settings.rememberEmoji(emoji) }
    }

    private fun deleteOne() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
        }
    }

    /** Swipe left on delete: selects [steps] words before the cursor. */
    private fun select(steps: Int) {
        val ic = currentInputConnection ?: return
        if (selectAnchor < 0) {
            val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return
            selectAnchor = extracted.startOffset + maxOf(extracted.selectionStart, extracted.selectionEnd)
            selectBefore = ic.getTextBeforeCursor(SELECT_LOOKBACK, 0)?.toString().orEmpty()
        }
        val start = selectAnchor - wordsBack(selectBefore, steps)
        ic.setSelection(start, selectAnchor)
    }

    private fun selectEnd(delete: Boolean) {
        val ic = currentInputConnection
        if (ic != null && selectAnchor >= 0) {
            if (delete) ic.commitText("", 1) else ic.setSelection(selectAnchor, selectAnchor)
        }
        selectAnchor = -1
        selectBefore = ""
    }

    private fun enter() {
        val info = currentInputEditorInfo
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = info != null && info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED && !noEnterAction) {
            currentInputConnection?.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    /** Back to the keyboard the user came from. */
    private suspend fun switchBack() {
        val imm = getSystemService(InputMethodManager::class.java)
        val used = imm?.let { skippedOver(it, vollaApp.settings.current().lastLanguage) }
        if (used != null) {
            switchInputMethod(used.first, used.second)
        } else if (!switchToPreviousInputMethod()) {
            imm?.showInputMethodPicker()
        }
    }

    /**
     * The globe key steps through all languages of a keyboard (German, Russian, then this one), so the last one may
     * only have been passed on the way here. Nothing tells them apart but the language: if the last one is neither
     * that of the phone nor the one [dictated] nor the one of the text in the field, this is the same keyboard in a
     * language that is. Null: the last one is right.
     */
    private fun skippedOver(imm: InputMethodManager, dictated: String): Pair<String, InputMethodSubtype>? {
        val last = imm.lastInputMethodSubtype ?: return null
        val (id, subtypes) = imm.enabledInputMethodList.asSequence()
            .filter { it.packageName != packageName }
            .map { it.id to imm.getEnabledInputMethodSubtypeList(it, true) }
            .firstOrNull { (_, subtypes) -> last in subtypes } ?: return null
        val locales = resources.configuration.locales
        val phone = List(locales.size()) { Catalog.baseLanguage(locales[it].toLanguageTag()) }
        val wanted = (listOf(dictated) + phone).filter { it.isNotEmpty() }.map(Catalog::baseLanguage)
        if (last.tag.isEmpty() || Catalog.baseLanguage(last.tag) in wanted || isWritingIn(last)) return null
        val other = wanted.firstNotNullOfOrNull { l -> subtypes.find { it.tag.isNotEmpty() && Catalog.baseLanguage(it.tag) == l } }
        return other?.let { id to it }
    }

    /** Whether the text before the cursor is in the script of [keyboard], and that is not the Latin one, which says little. */
    private fun isWritingIn(keyboard: InputMethodSubtype): Boolean {
        val letter = currentInputConnection?.getTextBeforeCursor(SCRIPT_LOOKBACK, 0)?.lastOrNull { it.isLetter() } ?: return false
        val script = Character.UnicodeScript.of(letter.code)
        if (script == Character.UnicodeScript.LATIN) return false
        val code = ULocale.addLikelySubtags(ULocale.forLanguageTag(keyboard.tag)).script
        return runCatching { Character.UnicodeScript.forName(code) }.getOrNull() == script
    }

    /** The language tag; many keyboards only fill in the older locale ("de_CH"). */
    @Suppress("DEPRECATION")
    private val InputMethodSubtype.tag: String get() = languageTag.ifEmpty { locale.replace('_', '-') }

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

    companion object {
        private const val SELECT_LOOKBACK = 2_000
        private const val SCRIPT_LOOKBACK = 50
        private const val SELECT_GRACE_MS = 500L

        /**
         * Characters from the end of [text] back to the start of the [n]th word before it (with its spaces). Every
         * emoji counts as a word of its own: they usually stand in a row without spaces.
         */
        internal fun wordsBack(text: String, n: Int): Int {
            val chars = BreakIterator.getCharacterInstance().apply { setText(text) }
            fun before(i: Int) = chars.preceding(i).coerceAtLeast(0)
            var i = text.length
            repeat(n) {
                while (i > 0 && text[i - 1].isWhitespace()) i--
                if (i > 0 && isEmoji(text, before(i), i)) {
                    i = before(i)
                } else {
                    while (i > 0 && !text[i - 1].isWhitespace() && !isEmoji(text, before(i), i)) i = before(i)
                }
            }
            return text.length - i
        }

        /** Whether the character at [start] until [end] is an emoji: a pictogram, or a sign or digit drawn as one. */
        private fun isEmoji(text: String, start: Int, end: Int): Boolean {
            val first = text.codePointAt(start)
            return (first >= 0x2600 && Character.getType(first) == Character.OTHER_SYMBOL.toInt()) ||
                (start until end).any { text[it] == '\uFE0F' || text[it] == '\u20E3' }
        }
    }
}
