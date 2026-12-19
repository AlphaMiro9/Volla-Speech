package app.vollaspeech.transcribe

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import app.vollaspeech.R
import app.vollaspeech.captions.CaptionsActivity
import app.vollaspeech.captions.CaptionsService
import app.vollaspeech.tile.QuickTile
import app.vollaspeech.ui.main.DismissedHints
import app.vollaspeech.ui.main.Extra
import app.vollaspeech.ui.main.MainActivity
import app.vollaspeech.ui.theme.VollaTheme

/** Recordings and videos to text: opened from the home page, or with a file shared by another app. */
class TranscribeActivity : ComponentActivity() {
    private val vm: TranscribeViewModel by viewModels()
    private var offerTile by mutableStateOf(false)

    private val pickAudio = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::open) }
    private val pickVideo = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::open) }
    private val save = registerForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { to ->
        if (to != null) {
            vm.saveSubtitles(to) { ok ->
                Toast.makeText(this, if (ok) R.string.done else R.string.status_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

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
                TranscribeScreen(
                    vm = vm,
                    onBack = ::finish,
                    onPickAudio = { pickAudio.launch(arrayOf("audio/*", "application/ogg")) },
                    onPickVideo = { pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                    onShare = { text ->
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                        startActivity(Intent.createChooser(send, null))
                    },
                    onSaveSubtitles = { name -> save.launch("${name.substringBeforeLast('.').ifEmpty { "subtitles" }}.srt") },
                    onOpenApp = {
                        startActivity(Intent(this, MainActivity::class.java))
                        finish()
                    },
                    onCaptions = { on ->
                        if (on) startActivity(Intent(this, CaptionsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        else stopService(Intent(this, CaptionsService::class.java))
                    },
                    offerTile = offerTile,
                    onAddTile = {
                        if (Build.VERSION.SDK_INT >= 33) QuickTile.Captions.requestAdd(this) { offerTile = false }
                    },
                    onDismissTile = {
                        DismissedHints.add(this, Extra.Captions.name)
                        offerTile = false
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        offerTile = Build.VERSION.SDK_INT >= 33 && !QuickTile.Captions.isAdded(this) &&
            Extra.Captions.name !in DismissedHints.all(this)
    }
}
