package app.vollaspeech.ui.voice

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import app.vollaspeech.R
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

enum class OrbPhase { Idle, Loading, Listening, Processing, Done }

/** Held longer than this, the orb is push to talk. */
const val HOLD_MS = 450L

/**
 * The heart of the voice UI: a Material 3 Expressive shape that keeps morphing (cookie, burst, clover, flower...)
 * while you speak, breathes with your voice, rotates, and sends out rings. Its halo morphs in counter-rotation.
 * At rest it stands still: the keyboard stays open long after the last word, and every frame drawn costs battery.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VoiceOrb(
    phase: OrbPhase,
    level: () -> Float,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 112.dp,
    /** Push to talk: true while the orb is held down past [HOLD_MS], false on release. */
    onHoldChange: (Boolean) -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    // recording palette: the Material You colors, pushed to full strength (same hue, more chroma)
    val recPrimary = remember(colors.primary) { colors.primary.vivid() }
    val recTertiary = remember(colors.tertiary) { colors.tertiary.vivid() }
    val recSecondary = remember(colors.secondary) { colors.secondary.vivid() }
    val shapes = remember {
        listOf(
            MaterialShapes.Cookie9Sided, MaterialShapes.SoftBurst, MaterialShapes.Clover8Leaf,
            MaterialShapes.Cookie12Sided, MaterialShapes.Flower, MaterialShapes.Sunny, MaterialShapes.Puffy,
        ).map(RoundedPolygon::normalized)
    }
    val morphs = remember(shapes) { shapes.indices.map { Morph(shapes[it], shapes[(it + 1) % shapes.size]) } }
    val idleShape = remember { MaterialShapes.Cookie9Sided.normalized() }
    val idleMorph = remember { Morph(idleShape, MaterialShapes.Circle.normalized()) }

    val active = phase == OrbPhase.Listening || phase == OrbPhase.Loading

    // shape cycle: a springy morph to the next shape, faster when the voice is loud
    var index by remember { mutableIntStateOf(0) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (!active) {
            progress.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
            return@LaunchedEffect
        }
        while (true) {
            progress.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessVeryLow))
            index = (index + 1) % morphs.size
            progress.snapTo(0f)
        }
    }

    // 0 = resting, 1 = recording: drives the switch to the vivid recording palette and the glow
    val rec by animateFloatAsState(
        targetValue = if (phase == OrbPhase.Listening) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow),
        label = "rec",
    )

    // changes all the time: read only while drawing, so nothing is composed again
    val loudness = remember { Animatable(0f) }
    val currentLevel by rememberUpdatedState(level)
    LaunchedEffect(phase) {
        val bouncy = spring<Float>(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow)
        if (phase == OrbPhase.Listening) {
            snapshotFlow { currentLevel() }.collectLatest { loudness.animateTo(it, bouncy) }
        } else {
            loudness.animateTo(0f, bouncy)
        }
    }
    var pressed by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val isActive by rememberUpdatedState(active)
    val toggle by rememberUpdatedState(onClick)
    val holdChanged by rememberUpdatedState(onHoldChange)
    val pressScale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.86f
            phase == OrbPhase.Processing -> 0.92f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMedium),
        label = "press",
    )

    val clock = orbClock(running = active || phase == OrbPhase.Processing)

    val path = remember { android.graphics.Path() }
    val haloPath = remember { android.graphics.Path() }

    Box(
        modifier = modifier
            .size(size * 1.9f)
            // tap: start, tap again: stop. Hold: talk while held, release: stop.
            // Listening starts on touch-down, not on release, so no word is lost either way.
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        val startedHere = !isActive
                        if (startedHere) {
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            toggle()
                        }
                        val quick = withTimeoutOrNull(HOLD_MS) { tryAwaitRelease() }
                        if (quick == null) {
                            // held: push to talk
                            holdChanged(true)
                            tryAwaitRelease()
                            holdChanged(false)
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            toggle()
                        } else if (!startedHere) {
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            toggle()
                        }
                        pressed = false
                    },
                )
            }
            .semantics {
                role = Role.Button
                this.contentDescription = contentDescription
                onClick { toggle(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.toPx() / 2f
            val c = center
            val loud = loudness.value
            val time = clock()
            val spin = time / 14f * 360f
            val ripple = time / 2.4f % 1f
            val breathe = FastOutSlowInEasing.transform(1f - abs(time / 2.2f % 2f - 1f))
            val glowColor = lerp(colors.primary, recPrimary, rec)
            val bodyColors = listOf(
                glowColor, lerp(colors.tertiary, recTertiary, rec), lerp(colors.secondary, recSecondary, rec), glowColor,
            )

            // glow: a soft aura behind the orb that swells with the voice while recording
            if (rec > 0.01f) {
                drawCircle(
                    Brush.radialGradient(
                        listOf(glowColor.copy(alpha = rec * (0.35f + 0.35f * loud + 0.1f * breathe)), Color.Transparent),
                        center = c,
                        radius = r * (1.5f + 0.4f * loud),
                    ),
                    radius = r * (1.5f + 0.4f * loud),
                    center = c,
                )
            }

            // rings
            if (phase == OrbPhase.Listening) {
                for (k in 0 until 3) {
                    val f = (ripple + k / 3f) % 1f
                    drawCircle(
                        color = glowColor.copy(alpha = (1f - f) * (0.10f + 0.45f * loud)),
                        radius = r * (1.02f + f * (0.55f + 0.35f * loud)),
                        center = c,
                        style = Stroke(width = (2.dp.toPx() + 4.dp.toPx() * loud) * (1f - f)),
                    )
                }
            }

            val m = morphs[index]
            val p = progress.value
            val breath = if (active) 0.03f * breathe else 0f

            // halo: the next shape, larger, counter-rotating
            haloPath.rewind()
            (if (active) morphs[(index + 2) % morphs.size] else idleMorph).toPath(p, haloPath)
            val haloScale = (1.16f + 0.42f * loud + breath) * pressScale
            drawShape(c, r * haloScale, -spin * 0.6f) {
                drawPath(
                    haloPath.asComposePath(),
                    Brush.radialGradient(
                        listOf(
                            lerp(colors.primaryContainer, recPrimary, rec * 0.55f).copy(alpha = 0.85f),
                            lerp(colors.tertiaryContainer, recTertiary, rec * 0.55f).copy(alpha = 0.25f),
                        ),
                        center = Offset(0.5f, 0.5f), radius = 0.7f,
                    ),
                )
            }

            // body
            path.rewind()
            if (active || phase == OrbPhase.Processing) m.toPath(p, path) else idleMorph.toPath(0f, path)
            val bodyScale = (1f + 0.22f * loud + breath) * pressScale
            drawShape(c, r * bodyScale, spin) {
                drawPath(
                    path.asComposePath(),
                    Brush.sweepGradient(
                        bodyColors,
                        center = Offset(0.5f, 0.5f),
                    ),
                )
            }
        }

        AnimatedContent(
            targetState = phase,
            transitionSpec = {
                (scaleIn(spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow)) + fadeIn())
                    .togetherWith(scaleOut() + fadeOut())
            },
            contentKey = { ph ->
                when (ph) {
                    OrbPhase.Loading, OrbPhase.Processing -> 1
                    OrbPhase.Done -> 2
                    else -> 0
                }
            },
            label = "orbIcon",
        ) { ph ->
            when (ph) {
                OrbPhase.Loading, OrbPhase.Processing -> LoadingIndicator(
                    modifier = Modifier.size(size * 0.5f),
                    color = colors.onPrimary,
                )
                OrbPhase.Done -> Icon(
                    painterResource(R.drawable.ic_check), contentDescription,
                    tint = colors.onPrimary, modifier = Modifier.size(size * 0.36f),
                )
                else -> Icon(
                    painterResource(R.drawable.ic_mic), contentDescription,
                    tint = lerp(colors.onPrimary, Color.White, rec),
                    modifier = Modifier.size(size * 0.36f).graphicsLayer {
                        scaleX = 1f + 0.12f * loudness.value
                        scaleY = scaleX
                    },
                )
            }
        }
    }
}

/**
 * Seconds the orb has been moving; read it only while drawing. It picks up speed when [running] starts and runs down
 * when it ends, then no more frames are asked for.
 */
@Composable
private fun orbClock(running: Boolean): () -> Float {
    val time = remember { mutableFloatStateOf(0f) }
    val speed = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale == 0f) return@LaunchedEffect // animations are switched off in the system settings
        var last = withInfiniteAnimationFrameNanos { it }
        while (running || speed.floatValue > 0f) {
            withInfiniteAnimationFrameNanos { now ->
                val passed = (now - last) / 1e9f / scale
                last = now
                speed.floatValue = (speed.floatValue + if (running) passed / 0.3f else -passed / 0.9f).coerceIn(0f, 1f)
                time.floatValue += passed * speed.floatValue
            }
        }
    }
    return { time.floatValue }
}

/** The same hue with strong chroma and mid-high brightness: reads clearly as "recording" in light and dark. */
private fun Color.vivid(): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(toArgb(), hsv)
    hsv[1] = hsv[1].coerceAtLeast(0.62f)
    hsv[2] = 0.9f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** Draws a unit-square path centered at [c], scaled to radius [r] and rotated by [degrees]. */
private inline fun DrawScope.drawShape(
    c: Offset,
    r: Float,
    degrees: Float,
    crossinline block: DrawScope.() -> Unit,
) {
    rotate(degrees, pivot = c) {
        translate(c.x - r, c.y - r) {
            scale(2f * r, 2f * r, pivot = Offset.Zero) {
                block()
            }
        }
    }
}
