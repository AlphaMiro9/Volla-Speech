package app.vollaspeech.transcribe

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vollaspeech.R
import app.vollaspeech.captions.CaptionsService
import app.vollaspeech.ui.voice.CopyButton
import app.vollaspeech.ui.voice.LanguageChoice
import app.vollaspeech.ui.voice.LanguagePicker

/** Choose a file, then read its text; a video plays with its subtitles. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranscribeScreen(
    vm: TranscribeViewModel,
    onBack: () -> Unit,
    onPickAudio: () -> Unit,
    onPickVideo: () -> Unit,
    onShare: (String) -> Unit,
    onSaveSubtitles: (name: String) -> Unit,
    onOpenApp: () -> Unit,
    /** Switches the live subtitles over other apps, as their Quick Settings tile does. */
    onCaptions: (Boolean) -> Unit,
    /** Whether to point to that tile. */
    offerTile: Boolean,
    onAddTile: () -> Unit,
    onDismissTile: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val installed by vm.installed.collectAsStateWithLifecycle()
    val s = state
    // saved: Android may stop the app while the video fills the screen
    var full by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            if (!full) TopAppBar(
                title = {
                    Text(s?.name.orEmpty().ifEmpty { stringResource(R.string.transcribe) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back)) }
                },
                actions = {
                    val text = s?.result?.text.orEmpty()
                    if (text.isNotBlank()) {
                        IconButton(onClick = { onShare(text) }) {
                            Icon(painterResource(R.drawable.ic_share), stringResource(R.string.share_text))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(if (full) Modifier.fillMaxSize() else Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (s == null) {
                Start(onPickAudio, onPickVideo, onCaptions) {
                    AnimatedVisibility(offerTile) {
                        TileHint(onAddTile, onDismissTile)
                    }
                }
                return@Column
            }
            if (s.phase == TranscribeState.Phase.NoLanguage) {
                Problem(stringResource(R.string.languages_none)) {
                    Button(onClick = onOpenApp) { Text(stringResource(R.string.open_app)) }
                }
                return@Column
            }
            KeepScreenOn(s.phase == TranscribeState.Phase.Working)
            val player = rememberVideoPlayer(s.uri, s.isVideo)
            if (player != null) VideoPlayer(player, s.result.cues, full, onFull = { full = it })
            if (full) return@Column
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LanguagePicker(
                    heard = s.result.lang,
                    choice = LanguageChoice(installed.flatMap { it.languages }.distinct(), s.language, vm::setLanguage),
                )
                Box(Modifier.weight(1f))
                CopyButton(s.result.text)
            }
            AnimatedVisibility(s.phase == TranscribeState.Phase.Working) { Progress(s.progress) }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    s.phase == TranscribeState.Phase.NoAudio -> Problem(stringResource(R.string.transcribe_no_audio))
                    s.phase == TranscribeState.Phase.Failed -> Problem(stringResource(R.string.status_error)) {
                        Button(onClick = { vm.setLanguage(s.language) }) { Text(stringResource(R.string.retry)) }
                    }
                    s.phase == TranscribeState.Phase.Done && s.result.text.isBlank() -> Problem(stringResource(R.string.transcribe_no_speech))
                    player != null -> CueList(s.result.cues, player)
                    else -> FullText(s.result.text)
                }
            }
            if (s.isVideo && s.phase == TranscribeState.Phase.Done && s.result.cues.isNotEmpty()) {
                FilledTonalButton(onClick = { onSaveSubtitles(s.name) }, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    Icon(painterResource(R.drawable.ic_captions), null)
                    Text(stringResource(R.string.subtitles_save), Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

/** The page before a file is chosen: the picture takes what is left above, so the buttons lie near the thumb. */
@Composable
private fun Start(onPickAudio: () -> Unit, onPickVideo: () -> Unit, onCaptions: (Boolean) -> Unit, hint: @Composable () -> Unit) {
    val captions by CaptionsService.state.collectAsStateWithLifecycle()
    // their small window opens at the bottom: the switch moves up, or it would lie underneath
    val bottom by animateDpAsState(if (captions != null) 168.dp else 72.dp, label = "bottom")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(top = 8.dp, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.transcribe_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SoundToText(Modifier.fillMaxWidth().weight(1f))
            FileKind(R.drawable.ic_audio, stringResource(R.string.transcribe_audio), onPickAudio)
            FileKind(R.drawable.ic_video, stringResource(R.string.transcribe_video), onPickVideo)
            CaptionsSwitch(captions != null, onCaptions)
            hint()
        }
    }
}

@Composable
private fun CaptionsSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    Surface(
        checked = on,
        onCheckedChange = onChange,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().semantics { role = Role.Switch },
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_captions), null)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.captions), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.captions_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Switch(checked = on, onCheckedChange = null)
        }
    }
}

/** Looks like the hints on the home page, in line with the buttons above; the switch there says what it is about. */
@Composable
private fun TileHint(onAdd: () -> Unit, onDismiss: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // as high as the close button, so that icon, title and button share one line
            Box(Modifier.height(48.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_captions), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f)) {
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    Text(stringResource(R.string.setup_tile), style = MaterialTheme.typography.titleMedium)
                }
                FilledTonalButton(onClick = onAdd) { Text(stringResource(R.string.add)) }
            }
            IconButton(onClick = onDismiss) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.dismiss)) }
        }
    }
}

@Composable
private fun FileKind(icon: Int, title: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 26.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), null)
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Icon(painterResource(R.drawable.ic_chevron_right), null)
        }
    }
}

@Composable
private fun Progress(progress: Float?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (progress == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
        Text(
            stringResource(R.string.transcribe_working, ((progress ?: 0f) * 100).toInt()),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Problem(text: String, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        action()
    }
}

/** Paragraph by paragraph: an hour of speech is too much for one text on screen. */
@Composable
private fun FullText(text: String) {
    val paragraphs = remember(text) { text.split("\n\n") }
    SelectionContainer {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(paragraphs) { _, p -> Text(p, style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

/** Every subtitle with its time; the one being said is marked, and a tap goes there. */
@Composable
private fun CueList(cues: List<Cue>, player: VideoPlayerState) {
    val list = rememberLazyListState()
    val all by rememberUpdatedState(cues)
    val now by remember { derivedStateOf { all.indexOfLast { it.start <= player.position } } }
    LaunchedEffect(now) {
        if (now >= 0 && player.playing && !list.isScrollInProgress) list.animateScrollToItem((now - 1).coerceAtLeast(0))
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
        itemsIndexed(cues) { i, cue ->
            val current = i == now
            Surface(
                onClick = { player.seekTo(cue.start) },
                shape = MaterialTheme.shapes.medium,
                color = if (current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(clock(cue.start), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(cue.text, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}
