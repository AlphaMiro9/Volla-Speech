package app.vollaspeech.ui.main

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.vollaspeech.ui.theme.VollaTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            VollaTheme {
                HomeScreen(
                    vm = vm,
                    onOpenKeyboardSettings = { open(Settings.ACTION_INPUT_METHOD_SETTINGS) },
                    onOpenVoiceSettings = {
                        if (!open(Settings.ACTION_VOICE_INPUT_SETTINGS)) open(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                    },
                )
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
