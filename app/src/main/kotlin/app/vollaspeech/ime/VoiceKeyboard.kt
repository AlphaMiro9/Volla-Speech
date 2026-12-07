package app.vollaspeech.ime

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vollaspeech.R
import app.vollaspeech.engine.Recognizer
import app.vollaspeech.ui.voice.LanguageChoice
import app.vollaspeech.ui.voice.VoicePanel
import kotlin.math.abs

/** What the keys do; the service runs each on the text field, in order. */
class KeyboardActions(
    val orb: () -> Unit,
    val keyboard: () -> Unit,
    /** A delete or cursor gesture begins / ends: dictation pauses and goes on afterwards. */
    val editStart: () -> Unit,
    val editEnd: () -> Unit,
    val deleteOne: () -> Unit,
    /** Swipe left on delete: select this many words before the cursor. */
    val select: (Int) -> Unit,
    /** The swipe ended: delete the selection, or (swiped back) keep the text. */
    val selectEnd: (Boolean) -> Unit,
    val moveCursor: (right: Boolean) -> Unit,
    val enter: () -> Unit,
    val setup: () -> Unit,
)

/** The voice keyboard's surface: the shared voice panel with the keyboard switch, cursor, delete and enter keys. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VoiceKeyboard(
    recognizer: Recognizer,
    needsSetup: Boolean,
    languageChoice: LanguageChoice?,
    actions: KeyboardActions,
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
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(top = 12.dp, bottom = 12.dp),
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
                    SetupNeeded(onSetup = actions.setup, onKeyboard = actions.keyboard)
                } else {
                    VoicePanel(
                        state = state,
                        onOrbClick = actions.orb,
                        showTranscript = false,
                        languageChoice = languageChoice,
                        leading = {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Key(R.drawable.ic_keyboard, R.string.switch_keyboard, actions.keyboard, prominent = true)
                                CursorPad(actions)
                            }
                        },
                        trailing = {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                DeleteKey(actions)
                                Key(R.drawable.ic_keyboard_return, R.string.enter, actions.enter)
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
        modifier = Modifier.size(56.dp),
        colors = if (prominent) {
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        } else {
            IconButtonDefaults.filledTonalIconButtonColors()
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

/**
 * Delete: tap deletes one character, hold repeats (faster the longer it is held), swipe left selects word by word
 * and deletes the selection on release (swipe back to keep the text).
 */
@Composable
private fun DeleteKey(actions: KeyboardActions) {
    val haptics = LocalHapticFeedback.current
    val a by rememberUpdatedState(actions)
    var pressed by remember { mutableStateOf(false) }
    val label = stringResource(R.string.backspace)
    GestureSurface(
        pressed = pressed,
        width = 56.dp,
        height = 56.dp,
        modifier = Modifier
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
                    while (true) {
                        val wait = if (selecting) Long.MAX_VALUE else (nextRepeat - SystemClock.uptimeMillis()).coerceAtLeast(1)
                        val event = withTimeoutOrNull(wait) { awaitPointerEvent() }
                        if (event == null) {
                            repeating = true
                            a.deleteOne()
                            haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                            repeats++
                            nextRepeat = SystemClock.uptimeMillis() + (REPEAT_START_MS - repeats * 6).coerceAtLeast(REPEAT_MIN_MS)
                            continue
                        }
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
                    when {
                        selecting -> a.selectEnd(steps > 0)
                        !repeating -> a.deleteOne()
                    }
                    a.editEnd()
                    pressed = false
                }
            },
    ) {
        Icon(painterResource(R.drawable.ic_backspace), null, Modifier.size(24.dp))
    }
}

/**
 * Moves the cursor: tap a side for one character, hold to repeat, or drag along the pad to slide the cursor.
 */
@Composable
private fun CursorPad(actions: KeyboardActions) {
    val haptics = LocalHapticFeedback.current
    val a by rememberUpdatedState(actions)
    var pressed by remember { mutableStateOf(false) }
    val left = stringResource(R.string.cursor_left)
    val right = stringResource(R.string.cursor_right)
    GestureSurface(
        pressed = pressed,
        width = 104.dp,
        height = 48.dp,
        modifier = Modifier
            .semantics { contentDescription = "$left / $right" }
            .pointerInput(Unit) { cursorGestures(a, haptics::performHapticFeedback) { pressed = it } },
    ) {
        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_chevron_right), left, Modifier.size(22.dp).rotate(180f))
            Spacer(Modifier.width(28.dp))
            Icon(painterResource(R.drawable.ic_chevron_right), right, Modifier.size(22.dp))
        }
    }
}

private suspend fun PointerInputScope.cursorGestures(
    a: KeyboardActions,
    haptic: (HapticFeedbackType) -> Unit,
    onPressed: (Boolean) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    onPressed(true)
    haptic(HapticFeedbackType.KeyboardTap)
    a.editStart()
    val towardsRight = down.position.x > size.width / 2f
    val stepPx = 14.dp.toPx()
    val slop = viewConfiguration.touchSlop
    var dragging = false
    var repeating = false
    var moved = 0
    var nextRepeat = SystemClock.uptimeMillis() + REPEAT_DELAY_MS
    while (true) {
        val wait = if (dragging) Long.MAX_VALUE else (nextRepeat - SystemClock.uptimeMillis()).coerceAtLeast(1)
        val event = withTimeoutOrNull(wait) { awaitPointerEvent() }
        if (event == null) {
            repeating = true
            a.moveCursor(towardsRight)
            nextRepeat = SystemClock.uptimeMillis() + REPEAT_START_MS
            continue
        }
        val change = event.changes.firstOrNull { it.id == down.id } ?: break
        if (!change.pressed) break
        val dx = change.position.x - down.position.x
        if (!repeating && !dragging && abs(dx) > slop) dragging = true
        if (dragging) {
            change.consume()
            val target = (dx / stepPx).toInt()
            while (moved < target) { a.moveCursor(true); moved++; haptic(HapticFeedbackType.SegmentTick) }
            while (moved > target) { a.moveCursor(false); moved--; haptic(HapticFeedbackType.SegmentTick) }
        }
    }
    if (!dragging && !repeating) a.moveCursor(towardsRight)
    a.editEnd()
    onPressed(false)
}

private const val REPEAT_DELAY_MS = 400L
private const val REPEAT_START_MS = 90L
private const val REPEAT_MIN_MS = 35L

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
