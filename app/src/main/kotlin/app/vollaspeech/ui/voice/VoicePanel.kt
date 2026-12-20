package app.vollaspeech.ui.voice

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.vollaspeech.R
import app.vollaspeech.engine.Recognizer
import kotlinx.coroutines.delay
import java.util.Locale

fun Recognizer.State.orbPhase(): OrbPhase = when (phase) {
    Recognizer.Phase.Idle, Recognizer.Phase.Error -> OrbPhase.Idle
    Recognizer.Phase.Listening -> if (transcript.ready) OrbPhase.Listening else OrbPhase.Loading
    Recognizer.Phase.Finishing -> OrbPhase.Processing
    Recognizer.Phase.Done -> OrbPhase.Done
}

/** "de" -> "Deutsch", "uz_cyrillic" -> "Oʻzbek (Cyrillic)", in the UI language. */
fun languageName(code: String, locale: Locale = Locale.getDefault()): String {
    if (code.isEmpty()) return ""
    val parts = code.split('-', '_')
    val name = Locale.forLanguageTag(parts[0]).getDisplayLanguage(locale)
        .replaceFirstChar { it.titlecase(locale) }
        .ifEmpty { parts[0] }
    val variant = parts.drop(1).joinToString(", ") { it.replaceFirstChar { c -> c.titlecase(locale) } }
    return if (variant.isEmpty()) name else "$name ($variant)"
}

/** The language of the texts around it. In the keyboard, Compose's LocalLocale is the phone's, not the app's. */
private fun Context.uiLocale(): Locale = resources.configuration.locales[0]

/**
 * The voice surface used by the keyboard, the recognizer overlay and the try-it panel: language picker, copy,
 * live transcript, the orb, and two action slots beside it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VoicePanel(
    state: Recognizer.State,
    /** [Recognizer.level]; read only while drawing. */
    level: () -> Float,
    onOrbClick: () -> Unit,
    modifier: Modifier = Modifier,
    prompt: String? = null,
    transcriptHeight: Dp = 112.dp,
    leading: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit = {},
    /** Off when the text already goes somewhere visible (the keyboard writes into the text field). */
    showTranscript: Boolean = true,
    /** The language picker on the chip; without it the chip only shows the language heard. */
    languageChoice: LanguageChoice? = null,
    /** In place of the copy button while there is one. */
    wordOffer: WordOffer? = null,
) {
    val phase = state.orbPhase()
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (languageChoice != null) {
                // automatic: name what is being heard right now, once there are words of it
                val words = (phase == OrbPhase.Listening || phase == OrbPhase.Done) && state.transcript.latest.isNotBlank()
                val heard = if (words) state.transcript.lang else ""
                LanguagePicker(heard, languageChoice, listening = phase == OrbPhase.Listening || phase == OrbPhase.Loading)
            } else {
                LanguageChip(state.transcript.lang, visible = phase == OrbPhase.Listening || phase == OrbPhase.Done)
            }
            Box(Modifier.weight(1f))
            // the orb itself shows the state; only problems are spelled out
            AnimatedContent(
                targetState = errorText(state) ?: wordOffer,
                transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn()).togetherWith(slideOutVertically { -it / 2 } + fadeOut())
                },
                label = "status",
            ) { e ->
                when (e) {
                    is String -> Text(e, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                    is WordOffer -> WordOfferChip(e, Modifier.padding(start = 8.dp))
                    else -> CopyButton(state.transcript.text)
                }
            }
        }
        if (showTranscript) {
            LiveTranscript(
                transcript = state.transcript,
                placeholder = prompt ?: stringResource(R.string.speak_now),
                modifier = Modifier.fillMaxWidth().height(transcriptHeight).padding(horizontal = 24.dp, vertical = 8.dp),
            )
        } else {
            Spacer(Modifier.height(4.dp))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { leading() }
            VoiceOrb(
                phase = phase,
                level = level,
                onClick = onOrbClick,
                contentDescription = stringResource(
                    if (phase == OrbPhase.Listening || phase == OrbPhase.Loading) R.string.stop_listening else R.string.start_listening,
                ),
                size = 88.dp,
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { trailing() }
        }
    }
}

@Composable
private fun errorText(state: Recognizer.State): String? = when {
    state.orbPhase() != OrbPhase.Idle -> null
    state.error == null -> null
    state.error == Recognizer.PERMISSION -> stringResource(R.string.status_no_permission)
    state.error == Recognizer.NO_SOUND -> stringResource(R.string.status_no_sound)
    else -> stringResource(R.string.status_error)
}

/** Copies what was said; shows a check for a moment after. Hidden while there is nothing to copy. */
@Composable
internal fun CopyButton(text: String) {
    val context = LocalContext.current
    val clipLabel = stringResource(R.string.app_name)
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_500)
            copied = false
        }
    }
    LaunchedEffect(text) { copied = false }
    AnimatedVisibility(
        visible = text.isNotBlank(),
        enter = scaleIn(spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium)) + fadeIn(),
        exit = scaleOut() + fadeOut(),
    ) {
        TextButton(
            onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText(clipLabel, text))
                if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
                copied = true
            },
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier.height(36.dp),
        ) {
            AnimatedContent(targetState = copied, label = "copied") { done ->
                Icon(
                    painterResource(if (done) R.drawable.ic_check else R.drawable.ic_copy),
                    null,
                    Modifier.size(18.dp),
                )
            }
            Text(
                stringResource(if (copied) R.string.copied else R.string.copy),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

/**
 * Language chip that opens a menu: "Detect automatically" plus every downloaded language. With automatic detection it
 * names the language [heard], if any, and is ringed in the orb's colours, which run while [listening].
 */
@Composable
internal fun LanguagePicker(heard: String, choice: LanguageChoice, listening: Boolean = false) {
    val locale = LocalContext.current.uiLocale()
    var open by remember { mutableStateOf(false) }
    val auto = choice.selected == null
    val turns = rememberAutoTurns(auto, listening)
    val label = when {
        choice.selected != null -> languageName(choice.selected, locale)
        heard.isNotEmpty() -> languageName(heard, locale)
        else -> stringResource(R.string.auto_short)
    }
    Box {
        Surface(
            onClick = { open = true },
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Row(
                // inside the surface: around it is room for the finger, which is no part of the button
                (if (auto) Modifier.autoRing(turns) else Modifier).padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(if (auto) R.drawable.ic_auto else R.drawable.ic_translate),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp).then(if (auto) Modifier.twinkle(turns) else Modifier),
                )
                AnimatedContent(
                    targetState = label,
                    transitionSpec = {
                        (slideInVertically(spring(dampingRatio = 0.6f)) { it } + fadeIn())
                            .togetherWith(slideOutVertically { -it } + fadeOut())
                    },
                    label = "lang",
                ) { l ->
                    Text(l, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
                }
                Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.padding(start = 2.dp).size(18.dp).rotate(90f))
            }
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = MaterialTheme.shapes.large,
        ) {
            LanguageItem(stringResource(R.string.auto_detect), auto) {
                open = false
                choice.onSelect(null)
            }
            choice.options
                .sortedBy { languageName(it, locale) }
                .forEach { code ->
                    LanguageItem(languageName(code, locale), choice.selected == code) {
                        open = false
                        choice.onSelect(code)
                    }
                }
        }
    }
}

@Composable
private fun LanguageItem(text: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        },
        trailingIcon = if (selected) {
            { Icon(painterResource(R.drawable.ic_check), null, tint = MaterialTheme.colorScheme.primary) }
        } else {
            null
        },
        onClick = onClick,
    )
}

@Composable
private fun LanguageChip(code: String, visible: Boolean) {
    AnimatedVisibility(
        visible = visible && code.isNotEmpty(),
        enter = scaleIn(spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium)) + fadeIn(),
        exit = scaleOut() + fadeOut(),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_translate), null, Modifier.size(16.dp))
                AnimatedContent(
                    targetState = code,
                    transitionSpec = {
                        (slideInVertically(spring(dampingRatio = 0.6f)) { it } + fadeIn())
                            .togetherWith(slideOutVertically { -it } + fadeOut())
                    },
                    label = "lang",
                ) { c ->
                    Text(
                        languageName(c, LocalContext.current.uiLocale()),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
    }
}
