package app.vollaspeech.ui.main

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            VollaTheme {
                var languages by rememberSaveable { mutableStateOf(false) }
                BackHandler(enabled = languages) { languages = false }
                AnimatedContent(
                    targetState = languages,
                    transitionSpec = {
                        val dir = if (targetState) 1 else -1
                        val motion = spring<IntOffset>(dampingRatio = 0.9f, stiffness = 500f)
                        (slideInHorizontally(motion) { it * dir / 3 } + fadeIn())
                            .togetherWith(slideOutHorizontally(motion) { -it * dir / 3 } + fadeOut())
                    },
                    label = "page",
                ) { onLanguages ->
                    if (onLanguages) {
                        LanguagesScreen(vm, onBack = { languages = false })
                    } else {
                        HomeScreen(
                            vm = vm,
                            onOpenLanguages = { languages = true },
                            onOpenKeyboardSettings = { open(Settings.ACTION_INPUT_METHOD_SETTINGS) },
                            onOpenVoiceSettings = {
                                if (!open(Settings.ACTION_VOICE_INPUT_SETTINGS)) open(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                            },
                            onAddTile = if (Build.VERSION.SDK_INT >= 33) {
                                { DictationTileService.requestAdd(this@MainActivity) { vm.refreshSetup() } }
                            } else {
                                null
                            },
                            onOpenAppSettings = {
                                startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshSetup()
    }

    private fun open(action: String): Boolean = try {
        startActivity(Intent(action))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
