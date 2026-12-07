package app.vollaspeech.ui.main

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntOffset
import app.vollaspeech.tile.DictationTileService
import app.vollaspeech.ui.theme.VollaTheme

private enum class Page { Home, Languages, Settings }

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            VollaTheme {
                var page by rememberSaveable { mutableStateOf(Page.Home) }
                BackHandler(enabled = page != Page.Home) { page = Page.Home }
                AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                        val motion = spring<IntOffset>(dampingRatio = 0.9f, stiffness = 500f)
                        (slideInHorizontally(motion) { it * dir / 3 } + fadeIn())
                            .togetherWith(slideOutHorizontally(motion) { -it * dir / 3 } + fadeOut())
                    },
                    label = "page",
                ) { p ->
                    when (p) {
                        Page.Languages -> LanguagesScreen(vm, onBack = { page = Page.Home })
                        Page.Settings -> SettingsScreen(vm, onBack = { page = Page.Home }, onAction = ::setUp)
                        Page.Home -> HomeScreen(
                            vm = vm,
                            onOpenLanguages = { page = Page.Languages },
                            onOpenKeyboardSettings = { open(Settings.ACTION_INPUT_METHOD_SETTINGS) },
                            onOpenVoiceSettings = ::openVoiceSettings,
                            onAddTile = if (Build.VERSION.SDK_INT >= 33) {
                                { addTile() }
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
                            onOpenUrl = { url -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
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
            Extra.Keyboard -> if (vm.state.value.setup.keyboardEnabled) chooseKeyboard() else open(Settings.ACTION_INPUT_METHOD_SETTINGS)
            Extra.Recognizer -> openVoiceSettings()
            Extra.Tile -> if (Build.VERSION.SDK_INT >= 33) addTile()
        }
    }

    private fun chooseKeyboard() {
        getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }

    private fun openVoiceSettings() {
        if (!open(Settings.ACTION_VOICE_INPUT_SETTINGS)) open(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
    }

    @androidx.annotation.RequiresApi(33)
    private fun addTile() {
        DictationTileService.requestAdd(this) { vm.refreshSetup() }
    }

    private fun open(action: String): Boolean = try {
        startActivity(Intent(action))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
