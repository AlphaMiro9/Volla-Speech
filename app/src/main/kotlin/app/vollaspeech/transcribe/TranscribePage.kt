package app.vollaspeech.transcribe

import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.vollaspeech.R
import app.vollaspeech.captions.CaptionsActivity
import app.vollaspeech.captions.CaptionsService
import app.vollaspeech.tile.QuickTile
import app.vollaspeech.ui.main.DismissedHints
import app.vollaspeech.ui.main.Extra

/** Recordings and videos to text, with what the screen needs from Android: a page of the app, or a window of its own. */
@Composable
fun TranscribePage(vm: TranscribeViewModel, onBack: () -> Unit, onOpenApp: () -> Unit) {
    val activity = LocalActivity.current ?: return
    var offerTile by remember { mutableStateOf(false) }
    LifecycleResumeEffect(activity) {
        offerTile = Build.VERSION.SDK_INT >= 33 && !QuickTile.Captions.isAdded(activity) &&
            Extra.Captions.name !in DismissedHints.all(activity)
        onPauseOrDispose {}
    }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::open) }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::open) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { to ->
        if (to != null) {
            vm.saveSubtitles(to) { ok ->
                Toast.makeText(activity, if (ok) R.string.done else R.string.status_error, Toast.LENGTH_SHORT).show()
            }
        }
    }
    TranscribeScreen(
        vm = vm,
        onBack = onBack,
        onPickAudio = { pickAudio.launch(arrayOf("audio/*", "application/ogg")) },
        onPickVideo = { pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
        onShare = { text ->
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            activity.startActivity(Intent.createChooser(send, null))
        },
        onSaveSubtitles = { name -> save.launch("${name.substringBeforeLast('.').ifEmpty { "subtitles" }}.srt") },
        onOpenApp = onOpenApp,
        onCaptions = { on ->
            if (on) activity.startActivity(Intent(activity, CaptionsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            else activity.stopService(Intent(activity, CaptionsService::class.java))
        },
        offerTile = offerTile,
        onAddTile = {
            if (Build.VERSION.SDK_INT >= 33) QuickTile.Captions.requestAdd(activity) { offerTile = false }
        },
        onDismissTile = {
            DismissedHints.add(activity, Extra.Captions.name)
            offerTile = false
        },
    )
}
