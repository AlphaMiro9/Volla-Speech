package app.vollaspeech.ui.voice

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow

/**
 * What moves on the language button while the language is found automatically: a line that runs slowly around the button
 * and stars that twinkle one after the other. They move while listening; otherwise the line goes around once, closes to
 * a ring and rests, and then nothing is drawn any more.
 */
@Stable
internal class AutoMotion {
    /** Where the line's head is, in rounds. */
    val head = Animatable(0f)

    /** How much of the way round the line covers: 1 is a closed ring. */
    val length = Animatable(0f)

    /** Rounds of the twinkling. */
    val twinkle = Animatable(0f)

    suspend fun listen() = coroutineScope {
        launch { length.animateTo(RUNNING_LENGTH, tween(GROW_MS)) }
        launch { while (true) head.animateTo(head.value + 1f, tween(ROUND_MS, easing = LinearEasing)) }
        launch { while (true) twinkle.animateTo(twinkle.value + 1f, tween(TWINKLE_MS, easing = LinearEasing)) }
    }

    suspend fun rest() = coroutineScope {
        launch { length.animateTo(1f, tween(ROUND_MS, easing = LinearEasing)) }
        launch { head.animateTo(head.value + 1f, tween(ROUND_MS, easing = LinearEasing)) }
        launch {
            val end = ceil(twinkle.value) + 1f
            twinkle.animateTo(end, tween(((end - twinkle.value) * TWINKLE_MS).toInt(), easing = LinearEasing))
        }
    }

    private companion object {
        const val RUNNING_LENGTH = 0.55f
        const val GROW_MS = 900
        const val ROUND_MS = 4_000
        const val TWINKLE_MS = 2_700
    }
}

@Composable
internal fun rememberAutoMotion(auto: Boolean, listening: Boolean): AutoMotion {
    val motion = remember { AutoMotion() }
    LaunchedEffect(auto, listening) {
        when {
            !auto -> motion.length.snapTo(0f)
            // animations are switched off on this phone
            coroutineContext[MotionDurationScale]?.scaleFactor == 0f -> motion.length.snapTo(1f)
            listening -> motion.listen()
            else -> motion.rest()
        }
    }
    return motion
}

/** The line around the button, over a faint ring that is always there. */
@Composable
internal fun Modifier.autoRing(motion: AutoMotion): Modifier {
    val scheme = MaterialTheme.colorScheme
    return drawWithCache {
        val width = 1.5.dp.toPx()
        val round = CornerRadius((size.height - width) / 2)
        val way = Path().apply {
            addRoundRect(RoundRect(Rect(Offset.Zero, size).deflate(width / 2), round))
        }
        val measure = PathMeasure().apply { setPath(way, forceClosed = true) }
        val color = scheme.primary
        val stroke = Stroke(width)
        val piece = Path()
        onDrawWithContent {
            drawContent()
            drawPath(way, color, alpha = FAINT, style = stroke)
            val length = motion.length.value
            if (length >= 1f) return@onDrawWithContent drawPath(way, color, alpha = BRIGHT, style = stroke)
            // from the tail, which fades out, to the head
            for (i in 0 until PIECES) {
                val from = (motion.head.value - length + length * i / PIECES).mod(1f) * measure.length
                val to = from + length / PIECES * measure.length + SEAM // no gaps between the pieces
                piece.rewind()
                measure.getSegment(from, minOf(to, measure.length), piece)
                if (to > measure.length) measure.getSegment(0f, to - measure.length, piece)
                val fade = (i + 1f) / PIECES
                drawPath(piece, color, alpha = BRIGHT * (fade + (1f - fade) * length.pow(8)), style = stroke)
            }
        }
    }
}

/** The three stars of the automatic mode, each twinkling in its own time. */
@Composable
internal fun AutoStars(motion: AutoMotion, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier) {
        scale(size.width / 24f, pivot = Offset.Zero) {
            STARS.forEachIndexed { i, star ->
                // out and back within half of its round, the next one a third of a round later
                val t = (motion.twinkle.value - i / 3f).mod(1f) * 2f
                val low = if (motion.twinkle.value > i / 3f && t < 1f) (1f - cos(2 * PI * t).toFloat()) / 2 else 0f
                scale(1f - 0.65f * low, pivot = star.center) { drawPath(star.path, color, alpha = 1f - 0.5f * low) }
            }
        }
    }
}

private const val PIECES = 28
private const val SEAM = 0.7f

/** A hint, not a light: the text on the button stays what one sees first. */
private const val BRIGHT = 0.5f
private const val FAINT = 0.15f

private class Star(outline: String, val center: Offset) {
    val path = PathParser().parsePathString(outline).toPath()
}

/** The shapes of `ic_auto`, one by one. */
private val STARS = listOf(
    Star("M11.5,9.5L9,4L6.5,9.5L1,12l5.5,2.5L9,20l2.5,-5.5L17,12L11.5,9.5z", Offset(9f, 12f)),
    Star("M19,9l1.25,-2.75L23,5l-2.75,-1.25L19,1l-1.25,2.75L15,5l2.75,1.25L19,9z", Offset(19f, 5f)),
    Star("M19,15l-1.25,2.75L15,19l2.75,1.25L19,23l1.25,-2.75L23,19l-2.75,-1.25L19,15z", Offset(19f, 19f)),
)
