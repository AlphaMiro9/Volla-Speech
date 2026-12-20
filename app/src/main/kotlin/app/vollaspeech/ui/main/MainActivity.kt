package app.vollaspeech.ui.main

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntOffset
import app.vollaspeech.tile.QuickTile
import app.vollaspeech.transcribe.TranscribePage
import app.vollaspeech.transcribe.TranscribeViewModel
import app.vollaspeech.ui.theme.VollaTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class Page { Home, Languages, Dictionary, Settings, Transcribe }

/** How far a page goes along with the back gesture before the finger lets go. */
private const val BACK_PREVIEW = 0.35f
private const val BACK_MILLIS = 350

/** Pages are drawn above the home page, whichever of them comes or goes. */
private const val HOME_Z = -1f
private const val PAGE_Z = 1f

/**
 * Moves [pages] to [page], and during a back gesture to the home page in step with the finger (predictive back).
 * Letting go goes on from there; a cancelled gesture runs back. [onEdge] hears from which side the finger comes.
 */
@Composable
private fun PageTransitions(pages: SeekableTransitionState<Page>, page: Page, onEdge: (fromRight: Boolean) -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(page) { pages.animateTo(page) }
    PredictiveBackHandler(enabled = page != Page.Home) { events ->
        try {
            // a preview only: the page follows the finger a part of the way, letting go finishes it
            events.collect {
                onEdge(it.swipeEdge == BackEventCompat.EDGE_RIGHT)
                pages.seekTo(it.progress * BACK_PREVIEW, Page.Home)
            }
            onBack()
        } catch (e: CancellationException) {
            // this coroutine ends with the gesture, so the way back runs outside of it
            scope.launch {
                animate(pages.fraction, 0f) { value, _ ->
                    launch { if (value > 0f) pages.seekTo(value, Page.Home) else pages.snapTo(page) }
                }
            }
            throw e
        }
    }
}

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val recordings: TranscribeViewModel by viewModels()

    private val keyboardSwitched = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            vm.refreshSetup()
            if (!vm.keyboardEnabled) return
            contentResolver.unregisterContentObserver(this)
            startActivity(
                Intent(this@MainActivity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            VollaTheme {
                var page by rememberSaveable { mutableStateOf(Page.Home) }
                val pages = remember { SeekableTransitionState(page) }
                // the page leaves the way the finger moves: to the left when it comes from the right edge
                var toLeft by remember { mutableStateOf(false) }
                val goHome = {
                    toLeft = false
                    page = Page.Home
                }
                PageTransitions(pages, page, onEdge = { toLeft = it }, onBack = { page = Page.Home })
                rememberTransition(pages, label = "page").AnimatedContent(
                    transitionSpec = {
                        // a page lies on top of the home page and slides in and out; nothing fades, so texts never mix
                        if (targetState != Page.Home) {
                            val motion = spring<IntOffset>(dampingRatio = 0.9f, stiffness = 500f)
                            ContentTransform(slideInHorizontally(motion) { it }, slideOutHorizontally(motion) { -it / 4 }, PAGE_Z)
                        } else {
                            // even steps: the back gesture moves through this animation with the finger
                            val motion = tween<IntOffset>(BACK_MILLIS, easing = FastOutSlowInEasing)
                            val way = if (toLeft) -1 else 1
                            ContentTransform(slideInHorizontally(motion) { -way * it / 4 }, slideOutHorizontally(motion) { way * it }, HOME_Z)
                        }
                    },
                ) { p ->
                    when (p) {
                        Page.Languages -> LanguagesScreen(vm, onBack = goHome)
                        Page.Dictionary -> DictionaryScreen(vm, onBack = goHome)
                        Page.Settings -> SettingsScreen(vm, onBack = goHome, onAction = ::setUp)
                        Page.Transcribe -> {
                            TranscribePage(recordings, onBack = goHome, onOpenApp = { page = Page.Languages })
                            // once it has slid out, not while it still shows
                            DisposableEffect(Unit) { onDispose { if (!isChangingConfigurations) recordings.close() } }
                        }
                        Page.Home -> HomeScreen(
                            vm = vm,
                            onOpenLanguages = { page = Page.Languages },
                            onOpenDictionary = { page = Page.Dictionary },
                            onOpenTranscribe = { page = Page.Transcribe },
                            onOpenKeyboardSettings = ::openKeyboardSettings,
                            onOpenVoiceSettings = ::openVoiceSettings,
                            onAddTile = if (Build.VERSION.SDK_INT >= 33) {
                                { addTile(it) }
                            } else {
                                null
                            },
                            onOpenAppSettings = {
                                startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
                                )
                            },
                            onChooseKeyboard = ::chooseKeyboard,
                            onOpenSettings = { page = Page.Settings },
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(keyboardSwitched)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        contentResolver.unregisterContentObserver(keyboardSwitched)
        vm.refreshSetup()
        vm.checkUpdatesIfDue()
    }

    // the keyboard picker is a dialog: no onResume when it closes, but focus comes back
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) vm.refreshSetup()
    }

    /** Sets up one optional feature from the settings page. */
    private fun setUp(extra: Extra) {
        when (extra) {
            Extra.Keyboard -> if (vm.state.value.setup.keyboardEnabled) chooseKeyboard() else openKeyboardSettings()
            Extra.Recognizer -> openVoiceSettings()
            Extra.Tile -> if (Build.VERSION.SDK_INT >= 33) addTile(QuickTile.Dictation)
            Extra.Captions -> if (Build.VERSION.SDK_INT >= 33) addTile(QuickTile.Captions)
        }
    }

    /** Opens the system's list of keyboards, and comes back by itself once Volla Speech is switched on there. */
    private fun openKeyboardSettings() {
        if (!open(Settings.ACTION_INPUT_METHOD_SETTINGS)) return
        contentResolver.unregisterContentObserver(keyboardSwitched)
        contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_INPUT_METHODS), false, keyboardSwitched)
    }

    private fun chooseKeyboard() {
        getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }

    private fun openVoiceSettings() {
        if (!open(Settings.ACTION_VOICE_INPUT_SETTINGS)) open(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
    }

    @androidx.annotation.RequiresApi(33)
    private fun addTile(tile: QuickTile) {
        tile.requestAdd(this) { vm.refreshSetup() }
    }

    private fun open(action: String): Boolean = try {
        startActivity(Intent(action))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
