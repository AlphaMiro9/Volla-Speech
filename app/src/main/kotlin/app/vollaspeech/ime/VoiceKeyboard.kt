package app.vollaspeech.ime

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vollaspeech.R
import app.vollaspeech.engine.Recognizer
import app.vollaspeech.ui.voice.VoicePanel

/** The voice keyboard's surface: the shared voice panel plus keyboard, space, backspace and enter keys. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VoiceKeyboard(
    recognizer: Recognizer,
    needsSetup: Boolean,
    onOrb: () -> Unit,
    onKeyboard: () -> Unit,
    onBackspace: () -> Unit,
    onSpace: () -> Unit,
    onEnter: () -> Unit,
    onSetup: () -> Unit,
) {
    val state by recognizer.state.collectAsStateWithLifecycle()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.extraLarge.copy(
            bottomStart = MaterialTheme.shapes.extraSmall.bottomStart,
            bottomEnd = MaterialTheme.shapes.extraSmall.bottomEnd,
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(top = 12.dp, bottom = 8.dp),
        ) {
            AnimatedContent(
                targetState = needsSetup,
                transitionSpec = {
                    (scaleIn(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.92f) + fadeIn())
                        .togetherWith(scaleOut(targetScale = 0.92f) + fadeOut())
                },
                label = "setup",
            ) { setup ->
                if (setup) {
                    SetupNeeded(onSetup = onSetup, onKeyboard = onKeyboard)
                } else {
                    VoicePanel(
                        state = state,
                        onOrbClick = onOrb,
                        transcriptHeight = 96.dp,
                        leading = { Key(R.drawable.ic_keyboard, R.string.switch_keyboard, onKeyboard, prominent = true) },
                        trailing = { Key(R.drawable.ic_backspace, R.string.backspace, onBackspace) },
                        footer = {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    onClick = onSpace,
                                    shape = MaterialTheme.shapes.extraLarge,
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    modifier = Modifier.weight(1f).height(48.dp),
                                ) {
                                    Icon(
                                        painterResource(R.drawable.ic_space_bar),
                                        stringResource(R.string.space),
                                        Modifier.padding(12.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Key(R.drawable.ic_keyboard_return, R.string.enter, onEnter)
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Key(icon: Int, label: Int, onClick: () -> Unit, prominent: Boolean = false) {
    FilledTonalIconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        modifier = Modifier.size(if (prominent) 64.dp else 56.dp),
        colors = if (prominent) {
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        } else {
            IconButtonDefaults.filledTonalIconButtonColors()
        },
    ) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(if (prominent) 28.dp else 24.dp))
    }
}

@Composable
private fun SetupNeeded(onSetup: () -> Unit, onKeyboard: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.ime_setup_needed),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Key(R.drawable.ic_keyboard, R.string.switch_keyboard, onKeyboard)
            Spacer(Modifier.width(16.dp))
            Button(onClick = onSetup) { Text(stringResource(R.string.open_app)) }
        }
    }
}
