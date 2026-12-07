package app.vollaspeech.ui.voice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vollaspeech.models.ModelRepository
import app.vollaspeech.vollaApp
import kotlinx.coroutines.launch

/** The downloaded languages and the current choice; [selected] null means detect automatically. */
class LanguageChoice(
    val options: List<String>,
    val selected: String?,
    val onSelect: (String?) -> Unit,
)

/**
 * The language picker's state from the saved settings: picking saves the choice for every place Volla Speech
 * listens, then calls [onChanged] (to continue a running session in the new language). Null until loaded or while
 * nothing is downloaded.
 */
@Composable
fun rememberLanguageChoice(onChanged: () -> Unit = {}): LanguageChoice? {
    val app = LocalContext.current.vollaApp
    val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val installed by app.models.installed.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val changed by rememberUpdatedState(onChanged)
    val s = settings ?: return null
    val langs = installed.flatMap { it.languages }.distinct()
    if (langs.isEmpty()) return null
    return LanguageChoice(
        options = langs,
        selected = if (s.autoDetect) null else ModelRepository.matchLanguage(s.fixedLanguage, langs),
        onSelect = { code ->
            scope.launch {
                if (code == null) app.settings.useAutoDetect() else app.settings.selectLanguage(code)
                changed()
            }
        },
    )
}
