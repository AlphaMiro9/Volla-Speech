package app.vollaspeech.transcribe

import android.content.pm.ActivityInfo
import android.net.Uri
import android.text.format.DateUtils
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.vollaspeech.R
import kotlinx.coroutines.delay
import kotlin.math.abs

/** A video and where it is; times in milliseconds. */
@Stable
class VideoPlayerState(val uri: Uri, start: Long = 0) {
    var position by mutableLongStateOf(start)
        private set
    var duration by mutableLongStateOf(0)
        private set
    var playing by mutableStateOf(false)
        private set
    /** Wider than high. */
    var wide by mutableStateOf(false)
        private set
    private var view: VideoView? = null

    internal fun attach(v: VideoView) {
        view = v
        // also after the app was in the background: the system takes the video away meanwhile
        v.setOnPreparedListener { video ->
            wide = video.videoWidth > video.videoHeight
            duration = v.duration.toLong().coerceAtLeast(0)
            v.seekTo(position.toInt().coerceAtLeast(1)) // 1: shows the first picture
        }
        v.setOnCompletionListener { playing = false }
        // the text still shows when the phone cannot play the pictures
        v.setOnErrorListener { _, _, _ ->
            playing = false
            true
        }
        v.setVideoURI(uri)
    }

    internal fun detach() {
        view?.stopPlayback()
        view = null
        playing = false
    }

    internal fun update() {
        val v = view ?: return
        playing = v.isPlaying
        if (playing) position = v.currentPosition.toLong()
    }

    fun toggle() {
        val v = view ?: return
        if (v.isPlaying) v.pause() else v.start()
        playing = v.isPlaying
    }

    fun seekTo(ms: Long) {
        position = ms
        view?.seekTo(ms.toInt())
    }
}

/** Null unless the file is a video. */
@Composable
internal fun rememberVideoPlayer(uri: Uri, isVideo: Boolean): VideoPlayerState? {
    if (!isVideo) return null
    val state = rememberSaveable(uri, saver = Saver<VideoPlayerState, Long>({ it.position }, { VideoPlayerState(uri, it) })) { VideoPlayerState(uri) }
    LaunchedEffect(state) {
        while (true) {
            state.update()
            delay(100)
        }
    }
    return state
}

/**
 * The video with its subtitles. A swipe up on it fills the screen, a swipe down, the back gesture or the button leaves it
 * again; the picture stays the same view all the while, so it plays on without a break.
 */
@Composable
internal fun VideoPlayer(state: VideoPlayerState, cues: List<Cue>, full: Boolean, onFull: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val screen = LocalWindowInfo.current.containerSize.height
    val maxHeight = with(LocalDensity.current) { (screen * 0.4f).toDp() }
    var controls by remember { mutableStateOf(true) }
    LaunchedEffect(controls, full, state.playing) {
        if (controls && full && state.playing) {
            delay(3_000)
            controls = false
        }
    }
    BackHandler(enabled = full) { onFull(false) }
    FillScreen(full, wide = state.wide)
    Column(modifier) {
        Box(
            if (full) Modifier.fillMaxSize().background(Color.Black) else Modifier.fillMaxWidth().heightIn(max = maxHeight),
            contentAlignment = Alignment.Center,
        ) {
            Box {
                AndroidView(
                    factory = { VideoView(it).also(state::attach) },
                    onRelease = { state.detach() },
                )
                if (!full) RoundCorners(Modifier.matchParentSize())
            }
            // above the picture, which would keep the touches
            Box(
                Modifier.matchParentSize()
                    .pointerInput(full) {
                        detectTapGestures { if (full) controls = !controls else state.toggle() }
                    }
                    .pointerInput(full) {
                        var way = 0f
                        detectVerticalDragGestures(
                            onDragStart = { way = 0f },
                            onDragEnd = { if (abs(way) > SWIPE.toPx()) onFull(way < 0) },
                        ) { _, dy -> way += dy }
                    },
            )
            Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                cues.lastOrNull { it.start <= state.position }?.takeIf { state.position < it.end }?.let { Subtitle(it.text, full) }
                AnimatedVisibility(full && controls) {
                    CompositionLocalProvider(LocalContentColor provides Color.White) {
                        Controls(state, full, onFull, Modifier.background(Color.Black.copy(alpha = 0.6f)).safeDrawingPadding().padding(horizontal = 16.dp))
                    }
                }
            }
        }
        if (!full) Controls(state, full, onFull)
    }
}

/** Covers the corners of what is below in the page's color: the video's own surface cannot be clipped. */
@Composable
private fun RoundCorners(modifier: Modifier) {
    val color = MaterialTheme.colorScheme.background
    Spacer(
        modifier.drawBehind {
            val corners = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(Offset.Zero, size))
                addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(CORNER.toPx())))
            }
            drawPath(corners, color)
        },
    )
}

private val CORNER = 24.dp

/** How far a finger has to move for the swipe into or out of the full screen. */
private val SWIPE = 48.dp

@Composable
private fun Subtitle(text: String, full: Boolean) {
    Text(
        text,
        style = if (full) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
        color = Color.White,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = if (full) 24.dp else 10.dp)
            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun Controls(state: VideoPlayerState, full: Boolean, onFull: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = state::toggle) {
            Icon(
                painterResource(if (state.playing) R.drawable.ic_pause else R.drawable.ic_play),
                stringResource(if (state.playing) R.string.pause else R.string.play),
            )
        }
        Slider(
            value = state.position.toFloat(),
            onValueChange = { state.seekTo(it.toLong()) },
            valueRange = 0f..state.duration.toFloat().coerceAtLeast(1f),
            modifier = Modifier.weight(1f),
        )
        Text(clock(state.position), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 12.dp))
        IconButton(onClick = { onFull(!full) }) {
            Icon(
                painterResource(if (full) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen),
                stringResource(if (full) R.string.back else R.string.fullscreen),
            )
        }
    }
}

/** While [on]: no system bars, and a [wide] picture lies across. */
@Composable
private fun FillScreen(on: Boolean, wide: Boolean) {
    val activity = LocalActivity.current ?: return
    DisposableEffect(on, wide) {
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (on) {
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            if (wide) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose {
            if (on) {
                bars.show(WindowInsetsCompat.Type.systemBars())
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
}

/** 7 s -> "0:07", in the digits of the app's language. */
internal fun clock(ms: Long): String = DateUtils.formatElapsedTime(ms / 1000).let { if (it.length == 5 && it[0] == '0') it.drop(1) else it }
