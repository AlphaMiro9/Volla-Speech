package app.vollaspeech.transcribe

import android.net.Uri
import android.text.format.DateUtils
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.vollaspeech.R
import kotlinx.coroutines.delay

/** A video and where it is; times in milliseconds. */
@Stable
class VideoPlayerState(val uri: Uri, start: Long = 0) {
    var position by mutableLongStateOf(start)
        private set
    var duration by mutableLongStateOf(0)
        private set
    var playing by mutableStateOf(false)
        private set
    private var view: VideoView? = null

    internal fun attach(v: VideoView) {
        view = v
        // also after the app was in the background: the system takes the video away meanwhile
        v.setOnPreparedListener {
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

@Composable
internal fun VideoPlayer(state: VideoPlayerState, cues: List<Cue>) {
    val screen = LocalWindowInfo.current.containerSize.height
    val maxHeight = with(LocalDensity.current) { (screen * 0.4f).toDp() }
    Column {
        Box(Modifier.fillMaxWidth().heightIn(max = maxHeight), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { VideoView(it).also(state::attach) },
                onRelease = { state.detach() },
            )
            val cue = cues.lastOrNull { it.start <= state.position }?.takeIf { state.position < it.end }
            if (cue != null) {
                Text(
                    cue.text,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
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
        }
    }
}

/** 7 s -> "0:07", in the digits of the app's language. */
internal fun clock(ms: Long): String = DateUtils.formatElapsedTime(ms / 1000).let { if (it.length == 5 && it[0] == '0') it.drop(1) else it }
