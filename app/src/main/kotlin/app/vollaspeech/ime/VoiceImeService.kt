package app.vollaspeech.ime

import android.Manifest
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.LocaleList
import android.os.SystemClock
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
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
import app.vollaspeech.settings.Dictionary
import app.vollaspeech.settings.Settings
import app.vollaspeech.ui.main.MainActivity
import app.vollaspeech.ui.theme.VollaTheme
import app.vollaspeech.ui.voice.WordOffer
import app.vollaspeech.ui.voice.rememberLanguageChoice
import app.vollaspeech.vollaApp
import java.text.BreakIterator
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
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
    /** The dictated text in the field so far (without [prefix]). */
    private var shown = ""
    /** Characters at the end of [shown] drawn faded: they have not settled yet. */
    private var shownUnsure = 0
    /** The field has [shown], as far as it tells: some never say what they hold. */
    private var inField = false
    /** Something was dictated into the field since the input view opened. */
    private var dictatedHere = false
    /** The field's text before the words of this session, as [noteLeftOff] last saw it. */
    private var noteBase: String? = null
    private var needsSetup by mutableStateOf(false)
    /** A word put right with another keyboard, offered for the dictionary. */
    private var wordOffer by mutableStateOf<WordOffer?>(null)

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
    /** The app language the input view was made for, see [appLocales]. */
    private var viewLocales: LocaleList = LocaleList.getEmptyLocaleList()
    /** Between onStartInputView and onFinishInputView: only then may the microphone be on. */
    private var viewStarted = false
    /** The keyboard's view, in a window that reaches higher. */
    private var inputView: View? = null
    /** When listening began (uptime). */
    private var listeningSince = 0L

    override fun onCreate() {
        super.onCreate()
        savedState.performAttach()
        savedState.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        recognizer = Recognizer(this)
        lifecycleScope.launch { for (e in edits) e() }
        // ready before the picker opens, not in the middle of its animation
        lifecycleScope.launch(Dispatchers.Default) { EmojiData.groups }
        vollaApp.prewarm()
    }

    override fun onCreateInputView(): View {
        window.window?.decorView?.let { root ->
            root.setViewTreeLifecycleOwner(this)
            root.setViewTreeViewModelStoreOwner(this)
            root.setViewTreeSavedStateRegistryOwner(this)
        }
        viewLocales = appLocales()
        val context = localized(viewLocales)
        return ComposeView(context).apply {
            layoutDirection = context.resources.configuration.layoutDirection // not taken from the context by itself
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
                        wordOffer = wordOffer,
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

    /** The language chosen for this app in the system settings (Android 13+); empty: the phone's language. */
    private fun appLocales(): LocaleList {
        if (Build.VERSION.SDK_INT < 33) return LocaleList.getEmptyLocaleList()
        return getSystemService(LocaleManager::class.java)?.applicationLocales ?: LocaleList.getEmptyLocaleList()
    }

    /** Activities get the app language from the system, a keyboard does not. */
    private fun localized(locales: LocaleList): Context {
        if (locales.isEmpty) return this
        return createConfigurationContext(Configuration(resources.configuration).apply { setLocales(locales) })
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    // a window as tall as the screen: see KeyboardWindow
    override fun setInputView(view: View) {
        super.setInputView(view)
        inputView = view
        KeyboardWindow.fill(this, view)
    }

    override fun updateFullscreenMode() {
        super.updateFullscreenMode()
        KeyboardWindow.fill(this, inputView)
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        KeyboardWindow.insets(inputView, outInsets)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        viewStarted = true
        if (restarting && takenAway()) startOver()
        // the app language was changed since the view was made
        if (!restarting && appLocales() != viewLocales) setInputView(onCreateInputView())
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        if (!restarting) edit { startListening() }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        viewStarted = false
        // keep what is already in the field; drop the rest of the session
        session?.cancel()
        if (recognizer.isActive) {
            // no time left for the newest words to settle: as they were heard last
            val text = recognizer.state.value.transcript.latest
            recognizer.cancel()
            currentInputConnection?.run {
                val wanted = text.isNotEmpty() && text != shown && !takenAway()
                if (wanted && getSelectedText(0).isNullOrEmpty()) setComposingText(prefix + text, 1)
                finishComposingText()
            }
            noteLeaving(text)
        }
        inField = false
        // switching to another keyboard ends the service after the field is gone: then what was noted while dictating
        if (dictatedHere) noteLeftOff()
        dictatedHere = false
        wordOffer = null
        recognizer.reset()
        resumeAfterEdit = false
        selectAnchor = -1
        selectBefore = ""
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
        if (takenAway()) return startOver()
        if (recognizer.state.value.phase != Recognizer.Phase.Listening) return
        if (newSelStart == newSelEnd) {
            // the cursor was put elsewhere: the next words would pull it back, so stop there and leave it
            if (cursorMoved()) pauseForSelection()
            return
        }
        // fields that select their whole text when they get the focus (address bars) are meant to be overwritten
        if (SystemClock.uptimeMillis() - listeningSince < SELECT_GRACE_MS) return
        // a late report of a selection that is already gone (swipe on delete)
        if (currentInputConnection?.getSelectedText(0).isNullOrEmpty()) return
        pauseForSelection()
    }

    override fun onDestroy() {
        // another keyboard took over while dictating: the field is gone, and the session ends before the input view
        if (recognizer.isActive) noteLeaving(recognizer.state.value.transcript.latest)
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
        val settings = app.settings.current()
        val config = app.models.engineConfig(settings)
        if (!viewStarted) return // closed again before its turn came
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        needsSetup = config == null || !granted
        if (needsSetup || config == null) return
        currentInputConnection?.finishComposingText() // words of a session that broke off stay
        goOnAtEnd(settings.words)
        noteBase = null
        prefix = separatorBeforeCursor()
        shown = ""
        shownUnsure = 0
        inField = false
        if (!recognizer.start(config, Recognizer.Endpointing.Dictation) { edit { finishAndCommit() } }) {
            needsSetup = recognizer.state.value.error == Recognizer.PERMISSION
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
        // every word at once, the ones that have not settled yet faded
        val text = t.latest
        val unsure = t.unsure
        // only what is new: setting the text again would undo a selection and put the cursor back at the end
        if (text.isEmpty() || (text == shown && unsure == shownUnsure)) return
        val ic = currentInputConnection ?: return
        if (takenAway()) return startOver()
        if (shown.isNotEmpty() && !ic.getSelectedText(0).isNullOrEmpty()) return pauseForSelection()
        shown = text
        shownUnsure = unsure
        dictatedHere = true
        ic.setComposingText(draft(prefix + text, unsure), 1)
        inField = !ic.getTextBeforeCursor(1, 0).isNullOrEmpty()
        if (SystemClock.uptimeMillis() - leftOffAt >= LEFT_OFF_EVERY_MS) noteLeftOff()
    }

    /**
     * [text] with its last [unsure] characters faded. The mark is a composing span: the field drops it with the
     * composing text, so it never stays in the text.
     */
    private fun draft(text: String, unsure: Int): CharSequence {
        if (unsure <= 0 || unsure > text.length) return text
        return SpannableString(text).apply {
            setSpan(
                ForegroundColorSpan(DRAFT_COLOR),
                text.length - unsure,
                text.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or Spanned.SPAN_COMPOSING,
            )
        }
    }

    /**
     * The cursor is no longer at the end of the words shown, as far as the field tells: put there with a tap. Late
     * reports of the cursor's place are no reason, so this asks the field itself.
     */
    private fun cursorMoved(): Boolean {
        if (!inField || shown.isEmpty()) return false
        val ic = currentInputConnection ?: return false
        val words = prefix + shown
        val before = ic.getTextBeforeCursor(words.length, 0) ?: return false
        return before.toString() != words
    }

    /**
     * Back from fixing a word with another keyboard: dictation goes on at the end, where it stopped, not at the fix.
     * Only if the text changed a little since (a fix, not another field); a cursor moved on purpose without changing
     * anything stays where it is. The word put right is offered for the dictionary, unless it is among [words].
     */
    private fun goOnAtEnd(words: List<String>) {
        val last = leftOff ?: return
        leftOff = null
        val ic = currentInputConnection ?: return
        if (last.field != fieldKey()) return
        val (text, cursor) = fieldText(ic) ?: return
        if (text == last.text || text == last.or) return
        offerWord(last, text, words)
        if (cursor == text.length) return
        if (ic.getSelectedText(0)?.isNotEmpty() == true) return
        val kept = text.commonPrefixWith(last.text).length + text.commonSuffixWith(last.text).length
        if (kept < last.text.length - FIX_MAX || abs(text.length - last.text.length) > FIX_MAX) return
        ic.setSelection(text.length, text.length)
    }

    /** Nothing is kept unless it is tapped; fields that hold secrets, or ask not to learn from them, get no offer. */
    private fun offerWord(last: LeftOff, text: String, words: List<String>) {
        val info = currentInputEditorInfo ?: return
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0 || isPassword(info.inputType)) return
        val word = Dictionary.corrected(last.text, text) ?: Dictionary.corrected(last.or, text) ?: return
        if (words.size >= Dictionary.MAX_WORDS || words.any { it.equals(word, ignoreCase = true) }) return
        wordOffer = WordOffer(
            word,
            onRemember = {
                edit {
                    vollaApp.settings.addWord(word)
                    // it counts from the next session on: at once, if nothing was said yet
                    if (recognizer.isActive && shown.isEmpty()) {
                        session?.cancel()
                        recognizer.cancel()
                        startListening()
                    }
                }
            },
            onDismiss = { wordOffer = null },
        )
    }

    private fun isPassword(inputType: Int): Boolean {
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT ->
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    /**
     * Notes the field as dictation leaves it, even if it can no longer be read: with the newest words [latest] if they
     * still got there, else with the words shown last.
     */
    private fun noteLeaving(latest: String) {
        val base = noteBase ?: return
        if (latest.isNotEmpty()) leftOff = LeftOff(fieldKey(), base + prefix + latest, base + prefix + shown)
    }

    /** Notes the field as it is now for [goOnAtEnd], if the cursor is at the end of its text; else keeps the last note. */
    private fun noteLeftOff() {
        leftOffAt = SystemClock.uptimeMillis()
        val ic = currentInputConnection ?: return
        val (text, cursor) = fieldText(ic) ?: return
        if (text.isEmpty() || cursor != text.length) return
        leftOff = LeftOff(fieldKey(), text)
        val words = prefix + shown
        if (recognizer.isActive && shown.isNotEmpty() && text.endsWith(words)) noteBase = text.dropLast(words.length)
    }

    /** The field's whole text and where the cursor is in it; null for fields that do not tell, or very long ones. */
    private fun fieldText(ic: InputConnection): Pair<String, Int>? {
        val before = ic.getTextBeforeCursor(FIELD_MAX, 0)?.toString() ?: return null
        val after = ic.getTextAfterCursor(FIELD_MAX, 0)?.toString() ?: return null
        if (before.length + after.length >= FIELD_MAX) return null
        return before + after to before.length
    }

    /** A field's text when this keyboard closed, the cursor at its end; [or]: what it may hold instead. */
    private class LeftOff(val field: String, val text: String, val or: String = text)

    /** Which field this is: the same one again after a switch to another keyboard and back. */
    private fun fieldKey(): String =
        currentInputEditorInfo?.let { "${it.packageName}/${it.fieldId}/${it.inputType}" }.orEmpty()

    /** The app emptied the field while dictating: the message was sent. Its text must not come back. */
    private fun takenAway(): Boolean {
        val ic = if (inField) currentInputConnection else null
        return ic?.getTextBeforeCursor(1, 0)?.isEmpty() == true && ic.getTextAfterCursor(1, 0)?.isEmpty() == true
    }

    /** Forgets what was dictated so far and goes on listening, for the next message. */
    private fun startOver() = edit {
        if (!recognizer.isActive || !takenAway()) return@edit // already done, or finished meanwhile
        session?.cancel()
        val lang = recognizer.state.value.transcript.lang
        recognizer.cancel()
        vollaApp.settings.rememberLanguage(lang)
        startListening()
    }

    /** Stops the session and commits its final text (formatted with punctuation and paragraphs). */
    private suspend fun finishAndCommit() {
        if (!recognizer.isActive) return
        session?.cancel()
        val t = recognizer.stop()
        val sent = takenAway()
        inField = false
        val ic = currentInputConnection ?: return
        if (t.text.isNotEmpty() && !sent) {
            dictatedHere = true
            ic.commitText(prefix + t.text + separatorAfterCursor(), 1)
            noteLeftOff()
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
            inField = false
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

    /** Back to the keyboard the user came from, in the language spoken here if it has that one. */
    private suspend fun switchBack() {
        val imm = getSystemService(InputMethodManager::class.java)
        val spoken = imm?.let { keyboardFor(it, vollaApp.settings.current()) }
        if (spoken != null) {
            switchInputMethod(spoken.first, spoken.second)
        } else if (!switchToPreviousInputMethod()) {
            imm?.showInputMethodPicker()
        }
    }

    /**
     * The last keyboard in the language chosen here or, with automatic detection, heard last. Its own last language
     * may only have been passed on the way: the globe key steps through all of them before it gets here.
     */
    private fun keyboardFor(imm: InputMethodManager, settings: Settings): Pair<String, InputMethodSubtype>? {
        val language = Catalog.baseLanguage(if (settings.autoDetect) settings.lastLanguage else settings.fixedLanguage)
        val last = imm.lastInputMethodSubtype ?: return null
        if (language.isEmpty() || Catalog.baseLanguage(last.tag) == language) return null
        val (id, subtypes) = imm.enabledInputMethodList.asSequence()
            .filter { it.packageName != packageName }
            .map { it.id to imm.getEnabledInputMethodSubtypeList(it, true) }
            .firstOrNull { (_, subtypes) -> last in subtypes } ?: return null
        return subtypes.find { Catalog.baseLanguage(it.tag) == language }?.let { id to it }
    }

    /** The language tag; many keyboards only fill in the older locale ("de_CH"). */
    @Suppress("DEPRECATION")
    private val InputMethodSubtype.tag: String get() = languageTag.ifEmpty { locale.replace('_', '-') }

    /** A space after dictated words that would otherwise run into the word after the cursor. */
    private fun separatorAfterCursor(): String {
        val after = currentInputConnection?.getTextAfterCursor(1, 0)
        return if (after.isNullOrEmpty() || !after[0].isLetterOrDigit()) "" else " "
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

    companion object {
        private const val SELECT_LOOKBACK = 2_000
        private const val SELECT_GRACE_MS = 500L
        private const val FIELD_MAX = 10_000
        /** Half-transparent grey: faded on light and dark fields alike. */
        private const val DRAFT_COLOR = 0x99808080.toInt()

        /**
         * The field as dictation left it, with the cursor at its end; see [goOnAtEnd]. Kept here: switching to another
         * keyboard ends this service, the process lives on.
         */
        private var leftOff: LeftOff? = null
        private var leftOffAt = 0L
        /** How often [leftOff] is noted while words come in: it reads the whole field. */
        private const val LEFT_OFF_EVERY_MS = 1_000L
        /** The most characters a fix with another keyboard changes. */
        private const val FIX_MAX = 200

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
