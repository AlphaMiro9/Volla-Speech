package app.vollaspeech.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.vollaspeech.recognizer.RecognizeActivity

/** Quick Settings tile: dictate from anywhere, the text lands in the clipboard. */
class DictationTileService : TileService() {

    override fun onTileAdded() = QuickTile.Dictation.setAdded(this, true)

    override fun onTileRemoved() = QuickTile.Dictation.setAdded(this, false)

    override fun onStartListening() {
        QuickTile.Dictation.setAdded(this, true)
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        val intent = Intent(this, RecognizeActivity::class.java)
            .putExtra(RecognizeActivity.EXTRA_TO_CLIPBOARD, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // on the lock screen, unlock first: the transcript goes to the clipboard of the unlocked user
        if (isLocked) unlockAndRun { openAndCollapse(intent) } else openAndCollapse(intent)
    }
}

/** Opens [intent] and closes the panel. */
@SuppressLint("StartActivityAndCollapseDeprecated")
internal fun TileService.openAndCollapse(intent: Intent) {
    if (Build.VERSION.SDK_INT >= 34) {
        startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
    } else {
        @Suppress("DEPRECATION")
        startActivityAndCollapse(intent)
    }
}
