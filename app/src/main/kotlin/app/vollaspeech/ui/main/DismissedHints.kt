package app.vollaspeech.ui.main

import android.content.Context
import androidx.core.content.edit

/** Setup hints the user has hidden for good; the settings page goes on listing what they offer. */
object DismissedHints {
    private const val KEY = "dismissed"

    private fun prefs(context: Context) = context.getSharedPreferences("setup", Context.MODE_PRIVATE)

    fun all(context: Context): Set<String> = prefs(context).getStringSet(KEY, null).orEmpty().toSet()

    /** Returns everything hidden by now. */
    fun add(context: Context, hint: String): Set<String> {
        val next = all(context) + hint
        prefs(context).edit { putStringSet(KEY, next) }
        return next
    }
}
