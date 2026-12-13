package app.vollaspeech.ime

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.vollaspeech.R
import app.vollaspeech.vollaApp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** An emoji held down: shown enlarged above the finger. [x] is its center, [y] its top, both in the picker. */
private data class Preview(val emoji: String, val x: Float, val y: Float)

/**
 * The emoji picker in place of the voice panel: one scrolling grid with the recent emoji on top, and a single bar below
 * with the category tabs between the keys [start] and [end]. [bottomSpace] is kept free below the keys.
 *
 * Tap picks an emoji. Holding one shows it enlarged, sliding on does the same with each emoji under the finger;
 * letting go picks the one shown, outside of the grid none.
 */
@Composable
fun EmojiPicker(
    onPick: (String) -> Unit,
    bottomSpace: Dp,
    modifier: Modifier = Modifier,
    start: @Composable () -> Unit,
    end: @Composable () -> Unit,
) {
    val context = LocalContext.current
    // read once per opening: the recent ones do not move around while picking
    val groups by produceState<List<EmojiGroup>?>(null) {
        val recent = context.vollaApp.settings.recentEmoji()
        val all = withContext(Dispatchers.Default) { EmojiData.groups }
        value = if (recent.isEmpty()) all else listOf(EmojiGroup(R.string.emoji_recent, "🕒", recent)) + all
    }
    var preview by remember { mutableStateOf<Preview?>(null) }
    var root by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(modifier.fillMaxWidth().onGloballyPositioned { root = it }) {
        EmojiGrid(
            groups = groups.orEmpty(),
            onPick = onPick,
            onPreview = { emoji, cell ->
                val r = root
                preview = if (emoji == null || cell == null || r == null || !cell.isAttached || !r.isAttached) {
                    null
                } else {
                    val at = r.localPositionOf(cell, Offset(cell.size.width / 2f, 0f))
                    Preview(emoji, at.x, at.y)
                }
            },
        ) { tabs ->
            val corners = MaterialTheme.shapes.extraLarge.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, corners)
                    .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = bottomSpace)
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                start()
                Box(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 4.dp)) { tabs() }
                end()
            }
        }
        preview?.let { p -> PreviewBubble(p, width = root?.size?.width ?: 0) }
    }
}

@Composable
private fun EmojiGrid(
    groups: List<EmojiGroup>,
    onPick: (String) -> Unit,
    /** The emoji under the holding finger and its cell; null when there is none. */
    onPreview: (String?, LayoutCoordinates?) -> Unit,
    /** The bar below the grid, around the tabs. */
    bar: @Composable (tabs: @Composable () -> Unit) -> Unit,
) {
    val grid = rememberLazyGridState()
    val cells = remember(groups) { EmojiCells() }
    val haptics = LocalHapticFeedback.current
    val show by rememberUpdatedState(onPreview)
    val onHold: (EmojiCells.Cell?) -> Unit = { cell ->
        if (cell != cells.held) {
            cells.held = cell
            if (cell != null) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            show(cell?.emoji, cell?.at)
        }
    }
    val scope = rememberCoroutineScope()
    // where each category's title sits in the grid
    val starts = remember(groups) { groups.runningFold(0) { at, g -> at + 1 + g.emoji.size }.dropLast(1) }
    val current by remember(starts) {
        derivedStateOf {
            // at the very end the last category is the current one, even if its title never reached the top
            if (grid.canScrollBackward && !grid.canScrollForward) {
                starts.lastIndex
            } else {
                starts.indexOfLast { it <= grid.firstVisibleItemIndex }.coerceAtLeast(0)
            }
        }
    }
    // a tick when scrolling into another category; a tapped tab has its own
    var jumping by remember { mutableStateOf(false) }
    LaunchedEffect(starts) {
        snapshotFlow { current }.drop(1).collect {
            if (!jumping) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }
    Column {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(CELL),
            state = grid,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 8.dp),
            modifier = Modifier.fillMaxWidth().height(GRID_HEIGHT).onGloballyPositioned { cells.grid = it },
        ) {
            groups.forEach { g ->
                item(span = { GridItemSpan(maxLineSpan) }, contentType = "title") {
                    Text(
                        stringResource(g.title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp).semantics { heading() },
                    )
                }
                items(g.emoji, contentType = { "emoji" }) { EmojiCell(it, cells, onPick, onHold) }
            }
        }
        bar {
            Tabs(groups, current) { i ->
                haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                scope.launch {
                    jumping = true
                    try {
                        grid.scrollToItem(starts[i])
                        repeat(2) { withFrameNanos {} } // until the new category is known
                    } finally {
                        jumping = false
                    }
                }
            }
        }
    }
}

/** The category tabs: more than fit, so they scroll, fade out at the edges and keep the [current] one in the middle. */
@Composable
private fun Tabs(groups: List<EmojiGroup>, current: Int, onSelect: (Int) -> Unit) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(current) {
        val tab = with(density) { TAB.toPx() }
        val width = snapshotFlow { scroll.viewportSize }.first { it > 0 } // 0 until it is laid out
        scroll.animateScrollTo((tab * (current + 0.5f) - width / 2f).roundToInt().coerceAtLeast(0))
    }
    Row(
        Modifier
            .fillMaxHeight()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val edge = 20.dp.toPx()
                val left = (scroll.value / edge).coerceAtMost(1f)
                val right = ((scroll.maxValue - scroll.value) / edge).coerceAtMost(1f)
                drawRect(
                    Brush.horizontalGradient(
                        0f to Color.Black.copy(alpha = 1f - left),
                        edge / size.width to Color.Black,
                        1f - edge / size.width to Color.Black,
                        1f to Color.Black.copy(alpha = 1f - right),
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            .horizontalScroll(scroll),
    ) {
        groups.forEachIndexed { i, g ->
            Tab(g.icon, stringResource(g.title), selected = i == current, onClick = { onSelect(i) }, Modifier.width(TAB))
        }
    }
}

@Composable
private fun Tab(icon: String, label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val color by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0f),
        label = "tab",
    )
    Box(
        modifier
            .fillMaxHeight()
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(40.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
            Emoji(icon, 22.dp, Modifier.graphicsLayer { alpha = if (selected) 1f else 0.6f })
        }
    }
}

/** The emoji cells on screen, to find the one under a finger that slides over the grid. */
@Stable
private class EmojiCells {
    class Cell(val emoji: String) {
        var at: LayoutCoordinates? = null
    }

    val shown = mutableSetOf<Cell>()
    var grid: LayoutCoordinates? = null

    /** The cell shown enlarged. */
    var held by mutableStateOf<Cell?>(null)

    /** The cell at [position], given in the coordinates of [from]. */
    fun find(from: Cell, position: Offset): Cell? {
        val start = from.at?.takeIf { it.isAttached } ?: return null
        fun LayoutCoordinates?.hit(): Boolean {
            if (this == null || !isAttached) return false
            val p = localPositionOf(start, position)
            return p.x >= 0 && p.y >= 0 && p.x < size.width && p.y < size.height
        }
        // cells scrolled halfway out reach beyond the grid
        return if (grid.hit()) shown.firstOrNull { it.at.hit() } else null
    }
}

@Composable
private fun EmojiCell(emoji: String, cells: EmojiCells, onPick: (String) -> Unit, onHold: (EmojiCells.Cell?) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val pick by rememberUpdatedState(onPick)
    val hold by rememberUpdatedState(onHold)
    var pressed by remember { mutableStateOf(false) }
    val cell = remember(emoji) { EmojiCells.Cell(emoji) }
    val held by remember(cells, cell) { derivedStateOf { cells.held == cell } }
    DisposableEffect(cells, cell) {
        cells.shown += cell
        onDispose { cells.shown -= cell }
    }
    Box(
        Modifier
            .height(CELL)
            .onGloballyPositioned { cell.at = it }
            .clip(MaterialTheme.shapes.medium)
            .background(if (pressed || held) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick { pick(emoji); true }
            }
            .pointerInput(cells, cell) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    pressed = true
                    try {
                        // true: tapped, false: scrolled away, null: held
                        val tapped = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            waitForUpOrCancellation()?.also { it.consume() } != null
                        }
                        if (tapped == true) pick(emoji)
                        if (tapped != null) return@awaitEachGesture
                        pressed = false // from here on the held cell is marked
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        hold(cell)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            change.consume() // the grid must not scroll under the enlarged emoji
                            val under = cells.find(cell, change.position)
                            if (!change.pressed) {
                                under?.let { pick(it.emoji) }
                                break
                            }
                            hold(under)
                        }
                    } finally {
                        pressed = false
                        hold(null)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Emoji(emoji, 28.dp)
    }
}

/** The enlarged emoji, growing out of its cell and following the finger from cell to cell; kept inside the picker, which ends at the window's edge. */
@Composable
private fun PreviewBubble(preview: Preview, width: Int) {
    val scale = remember { Animatable(0.3f) }
    LaunchedEffect(preview) {
        // the next emoji only gives a little bounce
        if (scale.value > 0.85f) scale.snapTo(0.85f)
        scale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow))
    }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 6.dp,
        modifier = Modifier
            .offset {
                val box = BUBBLE.toPx()
                IntOffset(
                    (preview.x - box / 2).coerceIn(0f, (width - box).coerceAtLeast(0f)).roundToInt(),
                    (preview.y - box - 8.dp.toPx()).coerceAtLeast(0f).roundToInt(),
                )
            }
            .size(BUBBLE)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                transformOrigin = TransformOrigin(0.5f, 1f)
            },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Emoji(preview.emoji, 68.dp) }
    }
}

/** [size] in dp, not sp: an emoji fills its cell whatever the font size setting. */
@Composable
private fun Emoji(emoji: String, size: Dp, modifier: Modifier = Modifier) {
    val fontSize = with(LocalDensity.current) { size.toSp() }
    Text(
        emoji,
        style = TextStyle(fontSize = fontSize),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
    )
}

private val GRID_HEIGHT = 264.dp
private val TAB = 46.dp
private val CELL = 44.dp
private val BUBBLE = 104.dp
