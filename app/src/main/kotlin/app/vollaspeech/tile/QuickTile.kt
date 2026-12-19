package app.vollaspeech.tile

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.service.quicksettings.TileService
import androidx.annotation.DrawableRes
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.core.content.edit
import app.vollaspeech.R

/** The app's Quick Settings tiles, and whether the user has them in the panel: the system tells only the tile itself. */
enum class QuickTile(
    private val service: Class<out TileService>,
    private val key: String,
    @param:StringRes private val label: Int,
    @param:DrawableRes private val icon: Int,
) {
    Dictation(DictationTileService::class.java, "added", R.string.tile_label, R.drawable.ic_mic),
    Captions(CaptionsTileService::class.java, "captions_added", R.string.captions, R.drawable.ic_captions),
    ;

    private fun prefs(context: Context) = context.getSharedPreferences("tile", Context.MODE_PRIVATE)

    fun isAdded(context: Context): Boolean = prefs(context).getBoolean(key, false)

    fun setAdded(context: Context, added: Boolean) = prefs(context).edit { putBoolean(key, added) }

    /** Android 13+: the system dialog that puts the tile into Quick Settings with one tap. */
    @RequiresApi(33)
    fun requestAdd(context: Context, onAdded: () -> Unit) {
        context.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
            ComponentName(context, service),
            context.getString(label),
            Icon.createWithResource(context, icon),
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
