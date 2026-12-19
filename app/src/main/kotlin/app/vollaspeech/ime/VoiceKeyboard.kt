package app.vollaspeech.ime

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vollaspeech.R
import app.vollaspeech.engine.Recognizer
import app.vollaspeech.ui.voice.LanguageChoice
import app.vollaspeech.ui.voice.VoicePanel
import app.vollaspeech.ui.voice.WordOffer

/** What the keys do; the service runs each on the text field, in order. */
class KeyboardActions(
    val orb: () -> Unit,
    val keyboard: () -> Unit,
    /** A delete gesture begins / ends: dictation pauses and goes on afterwards. */
    val editStart: () -> Unit,
    val editEnd: () -> Unit,
    val deleteOne: () -> Unit,
    /** Swipe left on delete: select this many words before the cursor. */
    val select: (Int) -> Unit,
    /** The swipe ended: delete the selection, or (swiped back) keep the text. */
    val selectEnd: (Boolean) -> Unit,
    val enter: () -> Unit,
    /** Opens / closes the emoji picker; dictation pauses while it is open. */
    val emojiOpen: () -> Unit,
    val emojiClose: () -> Unit,
    val emoji: (String) -> Unit,
    val setup: () -> Unit,
)

/** What the keyboard shows. */
private enum class Panel { Voice, Emoji, Setup }

/**
 * Space below the keys, the system's inset included. The gesture bar already brings some; without any bar the keys
 * would sit at the screen's edge, and above navigation buttons they need distance so neither is hit by mistake.
 */
@Composable
private fun bottomSpace(): Dp {
    val density = LocalDensity.current
    val inset = WindowInsets.navigationBars.getBottom(density)
    val buttons = WindowInsets.tappableElement.getBottom(density) > 0
    return with(density) { inset.toDp() } + if (inset == 0 || buttons) 44.dp else 28.dp
}

/**
 * The voice keyboard's surface: the shared voice panel with the keyboard switch, delete and enter keys, or the emoji
 * picker. [emojiKey]: show a key for the picker, besides holding enter.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VoiceKeyboard(
    recognizer: Recognizer,
    needsSetup: Boolean,
    emojiOpen: Boolean,
    emojiKey: Boolean,
    languageChoice: LanguageChoice?,
    wordOffer: WordOffer?,
    actions: KeyboardActions,
) {
    val state by recognizer.state.collectAsStateWithLifecycle()
    val level = recognizer.level.collectAsStateWithLifecycle()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.extraLarge.copy(
            bottomStart = MaterialTheme.shapes.extraSmall.bottomStart,
            bottomEnd = MaterialTheme.shapes.extraSmall.bottomEnd,
        ),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                .padding(top = 12.dp),
        ) {
            val bottom = bottomSpace()
            AnimatedContent(
                targetState = when {
                    emojiOpen -> Panel.Emoji
                    needsSetup -> Panel.Setup
                    else -> Panel.Voice
                },
                transitionSpec = {
                    val motion = spring<IntOffset>(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
                    val enter = if (targetState == Panel.Emoji) {
                        // the picker rises from the bottom bar, like a sheet
                        slideInVertically(motion) { it / 3 } + fadeIn(tween(160))
                    } else {
                        scaleIn(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.92f) + fadeIn()
                    }
                    val exit = if (initialState == Panel.Emoji) {
                        slideOutVertically(motion) { it / 3 } + fadeOut(tween(120))
                    } else {
                        scaleOut(targetScale = 0.92f) + fadeOut(tween(120))
                    }
                    // the new height at once: every step of it would make the app behind lay out again
                    enter.togetherWith(exit).using(SizeTransform(clip = false) { _, _ -> snap() })
                },
                // the window takes a frame or two to follow a new height: until then the panels stay on its bottom
                // edge, so nothing jumps when it does
                contentAlignment = Alignment.BottomCenter,
                label = "panel",
            ) { panel ->
                when (panel) {
                    Panel.Setup -> SetupNeeded(actions.setup, actions.keyboard, Modifier.padding(bottom = bottom))
                    Panel.Emoji -> EmojiPicker(
                        onPick = actions.emoji,
                        bottomSpace = bottom,
                        start = { Key(R.drawable.ic_mic, R.string.back, actions.emojiClose, prominent = true, size = 48.dp) },
                        end = { DeleteKey(actions, prominent = true, size = 48.dp) },
                    )
                    Panel.Voice -> VoicePanel(
                        state = state,
                        level = { level.value },
                        onOrbClick = actions.orb,
                        showTranscript = false,
                        languageChoice = languageChoice,
                        wordOffer = wordOffer,
                        modifier = Modifier.padding(bottom = bottom),
                        leading = {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (emojiKey) Key(R.drawable.ic_emoji, R.string.emoji, actions.emojiOpen)
                                Key(R.drawable.ic_keyboard, R.string.switch_keyboard, actions.keyboard, prominent = true)
                            }
                        },
                        trailing = {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                DeleteKey(actions)
                                EnterKey(actions)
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
private fun Key(icon: Int, label: Int, onClick: () -> Unit, prominent: Boolean = false, size: Dp = 56.dp) {
    FilledTonalIconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        modifier = Modifier.size(size),
        colors = if (prominent) {
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        } else {
            // like delete, which it sits opposite of
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    ) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(24.dp))
    }
}

/** A key surface that squares off a little while pressed, like the expressive icon buttons around it. */
@Composable
private fun GestureSurface(
    pressed: Boolean,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    content: @Composable () -> Unit,
) {
    val corner by animateDpAsState(
        if (pressed) 16.dp else height / 2,
        spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "corner",
    )
    Surface(
        shape = RoundedCornerShape(corner),
        color = if (pressed) MaterialTheme.colorScheme.secondaryContainer else color,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.width(width).height(height),
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

/** Enter: tap sends enter, hold opens the emoji picker. */
@Composable
private fun EnterKey(actions: KeyboardActions) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    GestureSurface(
        pressed = pressed,
        width = 56.dp,
        height = 56.dp,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.combinedClickable(
            interactionSource = source,
            indication = null,
            role = Role.Button,
            onLongClickLabel = stringResource(R.string.emoji),
            onLongClick = actions.emojiOpen,
            onClick = actions.enter,
        ),
    ) {
        Icon(
            painterResource(R.drawable.ic_keyboard_return),
            stringResource(R.string.enter),
            Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

/**
 * Delete: tap deletes one character, hold repeats (faster the longer it is held), swipe left selects word by word
 * and deletes the selection on release (swipe back to keep the text).
 */
@Composable
private fun DeleteKey(actions: KeyboardActions, prominent: Boolean = false, size: Dp = 56.dp) {
    val haptics = LocalHapticFeedback.current
    val a by rememberUpdatedState(actions)
    var pressed by remember { mutableStateOf(false) }
    val label = stringResource(R.string.backspace)
    GestureSurface(
        pressed = pressed,
        width = size,
        height = size,
        color = if (prominent) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier
            .systemGestureExclusion() // swiping left must not go back
            .semantics {
                role = Role.Button
                contentDescription = label
                onClick { a.editStart(); a.deleteOne(); a.editEnd(); true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    pressed = true
                    haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                    a.editStart()
                    val stepPx = 28.dp.toPx()
                    val slop = viewConfiguration.touchSlop
                    var repeating = false
                    var selecting = false
                    var steps = 0
                    var repeats = 0
                    var nextRepeat = SystemClock.uptimeMillis() + REPEAT_DELAY_MS
                    var lifted = false
                    try {
                        while (true) {
                            val wait = if (selecting) Long.MAX_VALUE else (nextRepeat - SystemClock.uptimeMillis()).coerceAtLeast(1)
                            val event = withTimeoutOrNull(wait) { awaitPointerEvent() }
                            // by the clock, not the timeout: a resting finger still sends small moves
                            if (!selecting && SystemClock.uptimeMillis() >= nextRepeat) {
                                repeating = true
                                a.deleteOne()
                                haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                                repeats++
                                nextRepeat = SystemClock.uptimeMillis() + (REPEAT_START_MS - repeats * 6).coerceAtLeast(REPEAT_MIN_MS)
                            }
                            if (event == null) continue
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val dx = change.position.x - down.position.x
                            if (!repeating && !selecting && dx < -slop) selecting = true
                            if (selecting) {
                                change.consume()
                                val s = ((-dx - slop) / stepPx).toInt().coerceAtLeast(0) + if (-dx > slop) 1 else 0
                                if (s != steps) {
                                    steps = s
                                    a.select(s)
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                }
                            }
                        }
                        lifted = true
                    } finally {
                        // not lifted: the key went away under the finger, which must not leave the gesture open
                        when {
                            selecting -> a.selectEnd(lifted && steps > 0)
                            lifted && !repeating -> a.deleteOne()
                        }
                        a.editEnd()
                        pressed = false
                    }
                }
            },
    ) {
        Icon(
            painterResource(R.drawable.ic_backspace),
            null,
            Modifier.size(24.dp),
            tint = if (prominent) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val REPEAT_DELAY_MS = 400L
private const val REPEAT_START_MS = 90L
private const val REPEAT_MIN_MS = 35L

@Composable
private fun SetupNeeded(onSetup: () -> Unit, onKeyboard: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.ime_setup_needed),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Key(R.drawable.ic_keyboard, R.string.switch_keyboard, onKeyboard, prominent = true)
            Spacer(Modifier.width(16.dp))
            Button(onClick = onSetup) { Text(stringResource(R.string.open_app)) }
        }
    }
}
