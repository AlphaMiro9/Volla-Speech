package app.vollaspeech.ui.voice

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/**
 * Turns (1 = once around) of what moves on the language button while the language is found automatically: one when the
 * button appears or is switched to automatic, and on and on while [listening]. At rest nothing moves, so nothing is
 * drawn.
 */
@Composable
internal fun rememberAutoTurns(auto: Boolean, listening: Boolean): State<Float> {
    val turns = remember { Animatable(0f) }
    LaunchedEffect(auto, listening) {
        if (!auto || coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        if (listening) {
            while (true) turns.animateTo(turns.value + 1f, tween(2_400, easing = LinearEasing))
        } else {
            turns.animateTo(floor(turns.value) + 2f, tween(1_800, easing = FastOutSlowInEasing))
        }
    }
    return turns.asState()
}

/** A ring in the orb's colours around the button, with the colours running along it by [turns]. */
@Composable
internal fun Modifier.autoRing(turns: State<Float>): Modifier {
    val c = MaterialTheme.colorScheme
    val colors = listOf(c.primary, c.tertiary, c.secondaryContainer, c.primary)
    return drawWithContent {
        drawContent()
        val line = 2.dp.toPx()
        val from = turns.value % 1f * size.width
        drawRoundRect(
            Brush.linearGradient(colors, Offset(from, 0f), Offset(from + size.width, 0f), TileMode.Repeated),
            topLeft = Offset(line / 2, line / 2),
            size = Size(size.width - line, size.height - line),
            cornerRadius = CornerRadius((size.height - line) / 2),
            style = Stroke(line),
        )
    }
}

/** The stars twinkle once per turn. */
internal fun Modifier.twinkle(turns: State<Float>): Modifier = graphicsLayer {
    val swing = sin(turns.value * 2 * PI).toFloat()
    rotationZ = 18f * swing
    scaleX = 1f + 0.18f * swing
    scaleY = scaleX
}
