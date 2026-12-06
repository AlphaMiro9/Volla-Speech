package app.vollaspeech.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import app.vollaspeech.R
import app.vollaspeech.recognizer.RecognizeActivity

/** Quick Settings tile: dictate from anywhere, the text lands in the clipboard. */
class DictationTileService : TileService() {

    override fun onTileAdded() = setAdded(this, true)

    override fun onTileRemoved() = setAdded(this, false)

    override fun onStartListening() {
        setAdded(this, true)
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val intent = Intent(this, RecognizeActivity::class.java)
            .putExtra(RecognizeActivity.EXTRA_TO_CLIPBOARD, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val open = {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
        // on the lock screen, unlock first: the transcript goes to the clipboard of the unlocked user
        if (isLocked) unlockAndRun(open) else open()
    }

    companion object {
        private const val PREFS = "tile"

        private fun setAdded(context: Context, added: Boolean) =
            context.getSharedPreferences(PREFS, MODE_PRIVATE).edit { putBoolean("added", added) }

        fun isAdded(context: Context): Boolean = context.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("added", false)

        /** Android 13+: the system dialog that puts the tile into Quick Settings with one tap. */
        @RequiresApi(33)
        fun requestAdd(context: Context, onAdded: () -> Unit) {
            context.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
                ComponentName(context, DictationTileService::class.java),
                context.getString(R.string.tile_label),
                Icon.createWithResource(context, R.drawable.ic_mic),
                context.mainExecutor,
            ) { result ->
                if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                    result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
                ) {
                    setAdded(context, true)
                    onAdded()
                }
            }
        }
    }
}
