package app.vollaspeech.ui.main

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.vollaspeech.R
import app.vollaspeech.models.Catalog
import app.vollaspeech.models.PackState
import app.vollaspeech.ui.failureText
import app.vollaspeech.ui.voice.languageName

/** What the guided steps can ask the screen to do. */
class SetupActions(
    val requestMic: () -> Unit,
    val download: (packId: String) -> Unit,
    val cancelDownload: (packId: String) -> Unit,
    val openLanguages: () -> Unit,
    val openKeyboardSettings: () -> Unit,
    /** Shows the system keyboard picker, to make Volla Speech the keyboard in use. */
    val chooseKeyboard: () -> Unit,
    val skipKeyboard: () -> Unit,
)

/**
 * First run, one thing at a time: a single card with the next step, its reason and one clear button.
 * Finished steps leave; the card itself leaves when the essentials are done.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GuidedSetup(state: HomeState, step: SetupStep, micBlocked: Boolean, actions: SetupActions) {
    val total = SetupStep.entries.size
    val number = step.ordinal + 1
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(24.dp)) {
            Text(
                stringResource(R.string.onb_step, number, total),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(8.dp))
            StepBar(number, total)
            Spacer(Modifier.height(24.dp))
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)) { it / 2 } + fadeIn())
                        .togetherWith(slideOutHorizontally { -it / 2 } + fadeOut())
                },
                label = "setupStep",
            ) { s ->
                when (s) {
                    SetupStep.Mic -> StepContent(
                        icon = R.drawable.ic_mic,
                        shapeIndex = 0,
                        title = stringResource(R.string.onb_mic_title),
                        body = stringResource(R.string.onb_mic_body),
                    ) {
                        PrimaryButton(stringResource(if (micBlocked) R.string.onb_mic_settings else R.string.allow), onClick = actions.requestMic)
                    }
                    SetupStep.Language -> LanguageStep(state, actions)
                    SetupStep.Keyboard -> StepContent(
                        icon = R.drawable.ic_keyboard,
                        shapeIndex = 2,
                        title = stringResource(R.string.onb_kb_title),
                        // Android wants it switched on in one place and chosen in another: both buttons stay in view
                        body = stringResource(if (state.setup.keyboardEnabled) R.string.onb_kb_choose_body else R.string.onb_kb_body),
                    ) {
                        val enabled = state.setup.keyboardEnabled
                        PrimaryButton(stringResource(R.string.onb_kb_enable), enabled = !enabled, done = enabled, onClick = actions.openKeyboardSettings)
                        Spacer(Modifier.height(8.dp))
                        PrimaryButton(stringResource(R.string.onb_kb_choose), enabled = enabled, onClick = actions.chooseKeyboard)
                        TextButton(onClick = actions.skipKeyboard) { Text(stringResource(R.string.later)) }
                    }
                }
            }
        }
    }
}

/** One piece per step, filled up to the current one. It stands still: anything moving would look like work in progress. */
@Composable
private fun StepBar(number: Int, total: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        repeat(total) { i ->
            Surface(
                shape = CircleShape,
                color = if (i < number) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.weight(1f).height(6.dp),
            ) {}
        }
    }
}

@Composable
private fun LanguageStep(state: HomeState, actions: SetupActions) {
    val locale = LocalLocale.current.platformLocale
    val pack = state.suggested
    // the phone's own language by name, whatever else the pack brings
    val own = Catalog.baseLanguage(locale.language).takeIf { it in pack.languages } ?: pack.languages.first()
    val main = languageName(own, locale)
    val others = (pack.languages - own).joinToString(", ") { languageName(it, locale) }
    val download = state.suggestedState
    val busy = download is PackState.Downloading || download == PackState.Installing
    StepContent(
        icon = R.drawable.ic_download,
        shapeIndex = 1,
        title = stringResource(R.string.onb_lang_title),
        body = stringResource(R.string.onb_lang_body, megabytes(pack.file.size, locale)) +
            if (others.isNotEmpty()) "\n" + stringResource(R.string.onb_lang_with, others) else "",
    ) {
        AnimatedContent(targetState = busy, label = "langStep") { loading ->
            if (loading) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    val p = (download as? PackState.Downloading)?.progress
                    LinearWavyProgressIndicator(
                        progress = { p ?: 1f },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    )
                    Text(
                        if (p != null) stringResource(R.string.downloading, (p * 100).toInt()) else stringResource(R.string.installing),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { actions.cancelDownload(pack.id) }) { Text(stringResource(R.string.cancel)) }
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    if (download is PackState.Failed) {
                        Text(
                            failureText(R.string.failed, download.reason),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    PrimaryButton(
                        if (download is PackState.Failed) stringResource(R.string.retry) else stringResource(R.string.onb_lang_button, main),
                    ) { actions.download(pack.id) }
                    TextButton(onClick = actions.openLanguages) { Text(stringResource(R.string.onb_lang_other)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StepContent(
    icon: Int,
    shapeIndex: Int,
    title: String,
    body: String,
    buttons: @Composable () -> Unit,
) {
    val spin by rememberInfiniteTransition(label = "stepIcon")
        .animateFloat(0f, 360f, infiniteRepeatable(tween(20_000, easing = LinearEasing)), label = "spin")
    val shape = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.SoftBurst, MaterialShapes.Clover8Leaf)[shapeIndex]
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(104.dp)) {
            Surface(
                shape = shape.toShape(),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(104.dp).rotate(spin),
            ) {}
            Icon(painterResource(icon), null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        buttons()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PrimaryButton(text: String, enabled: Boolean = true, done: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        if (done) Icon(painterResource(R.drawable.ic_check), stringResource(R.string.done), Modifier.padding(end = 8.dp))
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Optional extras once the essentials work. Each row leaves as soon as it is done or hidden,
 * and the whole card leaves with the last one.
 */
@Composable
fun ExtrasCard(
    extras: List<Extra>,
    onAction: (Extra) -> Unit,
    onDismiss: (Extra) -> Unit,
) {
    AnimatedVisibility(
        visible = extras.isNotEmpty(),
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(
                    stringResource(R.string.more_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                Extra.entries.forEach { extra ->
                    AnimatedVisibility(
                        visible = extra in extras,
                        enter = fadeIn() + expandVertically() + scaleIn(initialScale = 0.95f),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        ExtraRow(extra, done = false, onAction = { onAction(extra) }, onDismiss = { onDismiss(extra) })
                    }
                }
            }
        }
    }
}

/**
 * One optional feature: what it does and the button that sets it up; [done] shows a check instead.
 * [amongTiles]: listed under a heading that says tiles, so the dictation tile goes by its own name.
 */
@Composable
fun ExtraRow(extra: Extra, done: Boolean, onAction: () -> Unit, onDismiss: (() -> Unit)?, amongTiles: Boolean = false, container: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainerLow) {
    val (icon, title, body, action) = when (extra) {
        Extra.Keyboard -> listOf(R.drawable.ic_keyboard, R.string.setup_keyboard, R.string.setup_keyboard_body, R.string.set_up)
        Extra.Recognizer -> listOf(R.drawable.ic_auto, R.string.setup_recognizer, R.string.setup_recognizer_body, R.string.choose)
        Extra.Tile -> listOf(R.drawable.ic_mic, if (amongTiles) R.string.tile_label else R.string.setup_tile, R.string.setup_tile_body, R.string.add)
        Extra.Captions -> listOf(R.drawable.ic_captions, R.string.captions, R.string.captions_body, R.string.add)
    }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = container),
        leadingContent = { Icon(painterResource(icon), null) },
        trailingContent = when {
            done -> { { Icon(painterResource(R.drawable.ic_check), stringResource(R.string.done), tint = MaterialTheme.colorScheme.primary) } }
            onDismiss != null -> { { IconButton(onClick = onDismiss) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.dismiss)) } } }
            else -> null
        },
        supportingContent = {
            Column {
                Text(stringResource(body))
                if (!done) {
                    Row(horizontalArrangement = Arrangement.Start, modifier = Modifier.padding(top = 8.dp)) {
                        FilledTonalButton(onClick = onAction) { Text(stringResource(action)) }
                    }
                }
            }
        },
    ) {
        Text(stringResource(title))
    }
}
