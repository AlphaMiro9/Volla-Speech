package app.vollaspeech.tile

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.vollaspeech.captions.CaptionsActivity
import app.vollaspeech.captions.CaptionsService
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Quick Settings tile: live subtitles for whatever is playing, on and off. */
class CaptionsTileService : TileService() {
    private val scope = MainScope()
    private var watching: Job? = null

    override fun onTileAdded() = QuickTile.Captions.setAdded(this, true)

    override fun onTileRemoved() = QuickTile.Captions.setAdded(this, false)

    override fun onStartListening() {
        QuickTile.Captions.setAdded(this, true)
        // they also end elsewhere: in their window, or by the system
        watching?.cancel()
        watching = scope.launch { CaptionsService.state.map { it != null }.distinctUntilChanged().collect(::show) }
    }

    override fun onStopListening() {
        watching?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        if (CaptionsService.state.value != null) {
            stopService(Intent(this, CaptionsService::class.java))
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
