package app.vollaspeech.ui.voice

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.vollaspeech.engine.Recognizer
import app.vollaspeech.engine.TextPace
import app.vollaspeech.engine.Transcript

private enum class Tier { Committed, Open, Draft }

/**
 * The transcript as it forms: each new word springs up into place, and words settle in color once their sentence is
 * final. Scrolls along with the speaker.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveTranscript(
    transcript: Transcript,
    placeholder: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.headlineSmall,
) {
    val words = remember(transcript) {
        buildList {
            fun add(s: String, t: Tier) = s.split(' ').filter { it.isNotBlank() }.forEach { add(it to t) }
            add(transcript.committed, Tier.Committed)
            if (Recognizer.pace == TextPace.Draft) {
                // the words that have not settled yet stay faded
                val sure = (transcript.sure ?: transcript.open).split(' ').filter { it.isNotBlank() }
                val open = transcript.open.split(' ').filter { it.isNotBlank() }
                val n = open.zip(sure).takeWhile { (a, b) -> a == b }.count()
                open.forEachIndexed { i, w -> add(w to if (i < n) Tier.Open else Tier.Draft) }
            } else {
                add(transcript.open, Tier.Open)
            }
        }
    }
    val scroll = rememberScrollState()
    LaunchedEffect(words.size) { scroll.animateScrollTo(scroll.maxValue) }

    // older lines fade out under the top edge instead of being cut off mid-glyph
    val fade = 28.dp
    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (scroll.value > 0) {
                    drawRect(
                        Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, endY = fade.toPx()),
                        blendMode = BlendMode.DstIn,
                    )
                }
            }
            .verticalScroll(scroll),
    ) {
        if (words.isEmpty()) {
            Text(placeholder, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
        } else if (words.any { (w, _) -> w.any(::unspaced) }) {
            // unspaced scripts (Chinese, Khmer): one flowing text instead of words
            Text(transcript.text, style = style, color = MaterialTheme.colorScheme.onSurface)
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                words.forEachIndexed { i, (w, tier) ->
                    key(i) { Word(w, tier, style) }
                }
            }
        }
    }
}

/** Of a script written without spaces between words. */
private fun unspaced(c: Char): Boolean = when (Character.UnicodeScript.of(c.code)) {
    Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
    Character.UnicodeScript.KHMER, Character.UnicodeScript.THAI, Character.UnicodeScript.LAO,
    Character.UnicodeScript.MYANMAR,
    -> true
    else -> false
}

@Composable
private fun Word(text: String, tier: Tier, style: TextStyle) {
    val scheme = MaterialTheme.colorScheme
    val color by animateColorAsState(
        targetValue = when (tier) {
            Tier.Committed -> scheme.onSurface
            Tier.Open -> scheme.onSurface.copy(alpha = 0.82f)
            Tier.Draft -> scheme.onSurface.copy(alpha = 0.45f)
        },
        animationSpec = tween(320),
        label = "wordColor",
    )
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)) }
    Text(
        text = text,
        style = style,
        color = color,
        modifier = Modifier.graphicsLayer {
            val a = appear.value
            alpha = a.coerceIn(0f, 1f)
            translationY = (1f - a) * 14.dp.toPx()
            scaleX = 0.88f + 0.12f * a
            scaleY = scaleX
        },
    )
}
