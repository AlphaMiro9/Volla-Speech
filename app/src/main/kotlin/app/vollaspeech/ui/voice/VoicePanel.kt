package app.vollaspeech.ui.voice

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.vollaspeech.R
import app.vollaspeech.engine.Recognizer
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

/**
 * The voice surface used by the keyboard and by the recognizer overlay: language chip, live transcript, the orb,
 * and two action slots beside it (e.g. the keyboard switch on the left, backspace or done on the right).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VoicePanel(
    state: Recognizer.State,
    onOrbClick: () -> Unit,
    modifier: Modifier = Modifier,
    prompt: String? = null,
    transcriptHeight: Dp = 112.dp,
    leading: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit = {},
    footer: @Composable () -> Unit = {},
    /** Explains the orb under it: tap to start or stop, hold to talk. */
    showHint: Boolean = true,
) {
    val phase = state.orbPhase()
    var holding by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LanguageChip(state.transcript.lang, visible = phase == OrbPhase.Listening || phase == OrbPhase.Done)
            Box(Modifier.weight(1f))
            AnimatedContent(
                targetState = statusText(state),
                transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn()).togetherWith(slideOutVertically { -it / 2 } + fadeOut())
                },
                label = "status",
            ) { s ->
                Text(s, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LiveTranscript(
            transcript = state.transcript,
            placeholder = prompt ?: stringResource(R.string.speak_now),
            modifier = Modifier.fillMaxWidth().height(transcriptHeight).padding(horizontal = 24.dp, vertical = 8.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { leading() }
            VoiceOrb(
                phase = phase,
                level = state.level,
                onClick = onOrbClick,
                contentDescription = stringResource(
                    if (phase == OrbPhase.Listening || phase == OrbPhase.Loading) R.string.stop_listening else R.string.start_listening,
                ),
                size = 88.dp,
                onHoldChange = { holding = it },
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { trailing() }
        }
        if (showHint) OrbHint(phase, holding)
        footer()
    }
}

@Composable
private fun OrbHint(phase: OrbPhase, holding: Boolean) {
    val text = when (phase) {
        OrbPhase.Idle, OrbPhase.Done -> stringResource(R.string.hint_start)
        OrbPhase.Loading, OrbPhase.Listening -> stringResource(if (holding) R.string.hint_release else R.string.hint_stop)
        OrbPhase.Processing -> ""
    }
    AnimatedContent(
        targetState = text,
        transitionSpec = { (fadeIn() + slideInVertically { it / 3 }).togetherWith(fadeOut() + slideOutVertically { -it / 3 }) },
        label = "hint",
    ) { t ->
        Text(
            t,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(24.dp),
        )
    }
}

@Composable
private fun statusText(state: Recognizer.State): String = when (state.orbPhase()) {
    OrbPhase.Loading -> stringResource(R.string.status_loading)
    OrbPhase.Listening -> stringResource(R.string.status_listening)
    OrbPhase.Processing -> stringResource(R.string.status_processing)
    OrbPhase.Done -> stringResource(R.string.status_done)
    OrbPhase.Idle -> when (state.error) {
        null -> stringResource(R.string.status_tap_to_speak)
        Recognizer.PERMISSION -> stringResource(R.string.status_no_permission)
        else -> stringResource(R.string.status_error)
    }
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
                        languageName(c, LocalLocale.current.platformLocale),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
    }
}
