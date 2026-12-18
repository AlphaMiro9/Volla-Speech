package app.vollaspeech.ime

import android.inputmethodservice.InputMethodService
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * The keyboard's window reaches to the top of the screen, with the keyboard at its bottom. Android lets a window grow
 * a moment after its content asks for it; when the emoji picker made the keyboard taller, the keys first jumped down
 * and then back up. In a window that is already tall enough, the keyboard grows within one frame.
 *
 * Above the keyboard the window is see-through and lets touches through to the app: [insets] tells Android where the
 * keyboard begins, as the default would say the top of the window.
 */
internal object KeyboardWindow {
    /** After the service set its window back to the keyboard's height, and once the keyboard [view] is in it. */
    fun fill(service: InputMethodService, view: View?) {
        val window = service.window.window ?: return
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        window.findViewById<View>(android.R.id.inputArea)?.let { area ->
            area.layoutParams = area.layoutParams?.apply { height = ViewGroup.LayoutParams.MATCH_PARENT } ?: return@let
        }
        val params = view?.layoutParams as? FrameLayout.LayoutParams ?: return
        params.height = ViewGroup.LayoutParams.WRAP_CONTENT
        params.gravity = Gravity.BOTTOM
        view.layoutParams = params
    }

    /** The app's space ends at the keyboard's top, and touches above it are the app's. */
    fun insets(view: View?, out: InputMethodService.Insets) {
        if (view == null || !view.isShown) return
        val at = IntArray(2).also(view::getLocationInWindow)
        out.contentTopInsets = at[1]
        out.visibleTopInsets = at[1]
        out.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_VISIBLE
    }
}
