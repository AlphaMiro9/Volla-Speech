package app.vollaspeech.transcribe

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/** Words per line of the text the sound turns into, as shares of the line's width. */
private val LINES = listOf(
    listOf(0.20f, 0.34f, 0.14f, 0.24f),
    listOf(0.30f, 0.16f, 0.26f, 0.18f),
    listOf(0.16f, 0.28f, 0.22f),
)
private val COUNT = LINES.sumOf { it.size }
private const val GAP = 0.04f
private const val MILLIS = 10_000

/** What the page does, as a picture: the bars of a sound wave fall into place as the words of a text, and rise again. */
@Composable
fun SoundToText(modifier: Modifier = Modifier) {
    // read while drawing only, so nothing is composed or laid out again
    val time = rememberInfiniteTransition(label = "soundToText")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(MILLIS, easing = LinearEasing)), label = "time")
    // comes up from a quiet line of dots when the page opens
    val intro = remember { Animatable(0f) }
    LaunchedEffect(Unit) { intro.animateTo(1f, tween(1_800, easing = FastOutSlowInEasing)) }
    val sound = lerp(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondaryContainer, 0.35f)
    val text = MaterialTheme.colorScheme.secondaryContainer
    Canvas(modifier.graphicsLayer { alpha = intro.value }) {
        val t = time.value
        val w = minOf(size.width * 0.78f, size.height * 1.6f, 320.dp.toPx())
        val h = w * 0.5f
        val left = (size.width - w) / 2
        val lineHeight = h * 0.15f
        val lineStep = h * 0.30f
        var i = 0
        LINES.forEachIndexed { row, words ->
            var x = 0f
            words.forEach { share ->
                val order = i / (COUNT - 1f)
                // one after the other, first the bars on the side where reading starts
                val fall = settle(((t - 0.30f - order * 0.14f) / 0.12f))
                val rise = settle(((t - 0.82f - order * 0.06f) / 0.12f))
                val word = (fall - rise).coerceAtLeast(0f)
                val barWidth = w / COUNT * 0.42f
                val barHeight = barWidth + h * 0.75f * loudness(order, t) * intro.value
                val barX = (i + 0.5f) / COUNT * w
                // the word being said is lit while the text stands
                val said = (1f - abs((t - 0.58f) / 0.24f * COUNT - i)).coerceIn(0f, 1f)
                pill(
                    x = left + lerp(barX, (x + share / 2) * w, word),
                    y = size.height / 2 + lerp(0f, (row - 1) * lineStep, word),
                    size = Size(lerp(barWidth, share * w, word), lerp(barHeight, lineHeight, word)),
                    color = lerp(sound, text, (word - said).coerceIn(0f, 1f)),
                )
                x += share + GAP
                i++
            }
        }
    }
}

/** How high the bar at [at] (0..1) stands: whole turns of sine waves, so the loop has no seam. */
private fun loudness(at: Float, t: Float): Float {
    val turn = 2 * PI.toFloat()
    val wave = 0.5f + 0.5f * sin(turn * (at * 1.2f - t * 4)) * sin(turn * (at * 0.7f + t * 2))
    // quieter at both ends
    return wave * (0.35f + 0.65f * sin(PI.toFloat() * at))
}

/** 0..1 with a slight swing past the end. */
private fun settle(x: Float): Float {
    val p = x.coerceIn(0f, 1f) - 1
    return 1 + 2.2f * p * p * p + 1.2f * p * p
}

private fun DrawScope.pill(x: Float, y: Float, size: Size, color: androidx.compose.ui.graphics.Color) {
    val center = if (layoutDirection == LayoutDirection.Rtl) this.size.width - x else x
    drawRoundRect(
        color = color,
        topLeft = Offset(center - size.width / 2, y - size.height / 2),
        size = size,
        cornerRadius = CornerRadius(min(size.width, size.height) / 2),
    )
}
