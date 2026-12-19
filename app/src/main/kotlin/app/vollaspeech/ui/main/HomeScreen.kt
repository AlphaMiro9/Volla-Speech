package app.vollaspeech.ui.main

import android.Manifest
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vollaspeech.R
import app.vollaspeech.tile.QuickTile
import app.vollaspeech.ui.voice.VoicePanel
import app.vollaspeech.ui.voice.languageName
import app.vollaspeech.ui.voice.rememberLanguageChoice
import app.vollaspeech.update.AppUpdateCard

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(
    vm: MainViewModel,
    onOpenLanguages: () -> Unit,
    onOpenDictionary: () -> Unit,
    onOpenTranscribe: () -> Unit,
    onOpenKeyboardSettings: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onAddTile: ((QuickTile) -> Unit)?,
    onOpenAppSettings: () -> Unit,
    onChooseKeyboard: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val release by vm.appRelease.collectAsStateWithLifecycle()
    val voice by vm.recognizer.state.collectAsStateWithLifecycle()
    val level = vm.recognizer.level.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    val activity = LocalActivity.current
    var micAsked by rememberSaveable { mutableStateOf(false) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        micAsked = true
        vm.refreshSetup()
    }
    // denied for good: only the app settings can grant it now
    val micBlocked = micAsked && !state.setup.micGranted &&
        activity?.let { !ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.RECORD_AUDIO) } == true
    val setupActions = SetupActions(
        requestMic = { if (micBlocked) onOpenAppSettings() else micPermission.launch(Manifest.permission.RECORD_AUDIO) },
        download = vm::download,
        cancelDownload = vm::cancelDownload,
        openLanguages = onOpenLanguages,
        openKeyboardSettings = onOpenKeyboardSettings,
        chooseKeyboard = onChooseKeyboard,
        skipKeyboard = { vm.dismiss(HomeState.SKIPPED_KEYBOARD) },
    )

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            // one row: the title sits level with the settings icon
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings))
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (!state.loaded) return@LazyColumn
            val step = state.guidedStep

            item(key = "tagline") {
                Text(
                    stringResource(R.string.tagline),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }

            release?.let { r ->
                item(key = "appUpdate") {
                    AppUpdateCard(r.version)
                }
            }

            if (step != null) {
                // first run: one step at a time
                item(key = "guide") {
                    if (step == SetupStep.Keyboard) LaunchedEffect(Unit) { vm.keyboardStepShown() }
                    GuidedSetup(state, step, micBlocked, setupActions)
                }
            } else {
                // try it out
                item(key = "try") {
                    Section {
                        VoicePanel(
                            state = voice,
                            level = { level.value },
                            onOrbClick = vm::toggleTest,
                            prompt = stringResource(R.string.try_it),
                            languageChoice = rememberLanguageChoice(onChanged = { vm.restartTest() }),
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                }
                // languages: one highlighted entry, the list is its own page
                if (state.installed.isNotEmpty()) {
                    item(key = "languages") { LanguagesEntry(state, onOpenLanguages) }
                }
                item(key = "dictionary") { DictionaryEntry(state.settings.words, onOpenDictionary) }
                item(key = "transcribe") {
                    Entry(
                        icon = R.drawable.ic_captions,
                        title = stringResource(R.string.transcribe),
                        summary = stringResource(R.string.transcribe_summary),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = onOpenTranscribe,
                    )
                }
                // optional extras: only what is still open
                item(key = "extras") {
                    ExtrasCard(
                        extras = state.extras,
                        onAction = { extra ->
                            when (extra) {
                                Extra.Keyboard -> if (state.setup.keyboardEnabled) onChooseKeyboard() else onOpenKeyboardSettings()
                                Extra.Recognizer -> onOpenVoiceSettings()
                                Extra.Tile -> onAddTile?.invoke(QuickTile.Dictation)
                                Extra.Captions -> onAddTile?.invoke(QuickTile.Captions)
                            }
                        },
                        onDismiss = { vm.dismiss(it.name) },
                    )
                }
            }

            item(key = "about") {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_lock), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.about),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Section(title: String? = null, content: @Composable () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            if (title != null) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            content()
        }
    }
}

@Composable
private fun LanguagesEntry(state: HomeState, onClick: () -> Unit) {
    val locale = LocalLocale.current.platformLocale
    val bases = state.installedLanguages.map { it.substringBefore('-').substringBefore('_') }.distinct()
    val names = bases.take(3).joinToString(", ") { languageName(it, locale) } +
        if (bases.size > 3) " +${bases.size - 3}" else ""
    val fixed = state.fixedLanguage
    val summary = when {
        state.installedLanguages.isEmpty() -> stringResource(R.string.languages_none)
        fixed != null -> languageName(fixed, locale)
        else -> stringResource(R.string.languages_summary_auto, names)
    }
    Entry(
        icon = R.drawable.ic_translate,
        title = stringResource(R.string.languages),
        summary = summary,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        onClick = onClick,
    )
}

/** The user's own words: the newest ones, or what they are for. */
@Composable
private fun DictionaryEntry(words: List<String>, onClick: () -> Unit) {
    Entry(
        icon = R.drawable.ic_book,
        title = stringResource(R.string.dictionary),
        summary = when {
            words.isEmpty() -> stringResource(R.string.dictionary_empty)
            else -> words.take(3).joinToString(", ") + if (words.size > 3) " +${words.size - 3}" else ""
        },
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        onClick = onClick,
    )
}

/** Leads to a page of its own. */
@Composable
private fun Entry(icon: Int, title: String, summary: String, color: Color, contentColor: Color, onClick: () -> Unit, iconColor: Color = contentColor) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        color = color,
        contentColor = contentColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), null, tint = iconColor)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(summary, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(painterResource(R.drawable.ic_chevron_right), null, tint = iconColor)
        }
    }
}
