package app.vollaspeech.transcribe

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import app.vollaspeech.ui.main.MainActivity
import app.vollaspeech.ui.theme.VollaTheme

/** A recording or video shared by another app, to text. */
class TranscribeActivity : ComponentActivity() {
    private val vm: TranscribeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (vm.state.value == null && intent.action == Intent.ACTION_SEND) {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                // a file of this app's own is nothing another app may point to
                ?.takeIf { it.scheme == "content" }
                ?.let(vm::open)
        }
        setContent {
            VollaTheme {
                TranscribePage(
                    vm = vm,
                    onBack = ::finish,
                    onOpenApp = {
                        startActivity(Intent(this, MainActivity::class.java))
                        finish()
                    },
                )
            }
        }
    }
}
