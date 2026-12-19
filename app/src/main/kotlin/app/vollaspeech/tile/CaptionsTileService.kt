package app.vollaspeech.tile

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.vollaspeech.captions.CaptionsActivity
import app.vollaspeech.captions.CaptionsService

/** Quick Settings tile: live subtitles for whatever is playing, on and off. */
class CaptionsTileService : TileService() {

    override fun onTileAdded() = QuickTile.Captions.setAdded(this, true)

    override fun onTileRemoved() = QuickTile.Captions.setAdded(this, false)

    override fun onStartListening() {
        QuickTile.Captions.setAdded(this, true)
        show(CaptionsService.state.value != null)
    }

    override fun onClick() {
        if (CaptionsService.state.value != null) {
            stopService(Intent(this, CaptionsService::class.java))
            show(false)
        } else {
            openAndCollapse(Intent(this, CaptionsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun show(on: Boolean) {
        qsTile?.apply {
            state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }
}
