package app.vollaspeech.ui.main

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vollaspeech.R
import app.vollaspeech.ui.voice.VoicePanel
import app.vollaspeech.ui.voice.languageName

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(
    vm: MainViewModel,
    onOpenLanguages: () -> Unit,
    onOpenKeyboardSettings: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onAddTile: (() -> Unit)?,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val voice by vm.recognizer.state.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refreshSetup() }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) },
                subtitle = { Text(stringResource(R.string.tagline)) },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // try it out
            item(key = "try") {
                Section {
                    AnimatedContent(
                        targetState = state.ready,
                        transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.95f)).togetherWith(fadeOut()) },
                        label = "try",
                    ) { ready ->
                        if (ready) {
                            VoicePanel(
                                state = voice,
                                onOrbClick = vm::toggleTest,
                                prompt = stringResource(R.string.try_it),
                                modifier = Modifier.padding(vertical = 16.dp),
                            )
                        } else {
                            Welcome()
                        }
                    }
                }
            }

            // setup checklist
            item(key = "setup") {
                Section(title = stringResource(R.string.section_setup)) {
                    SetupRow(
                        done = state.setup.micGranted,
                        title = stringResource(R.string.setup_mic),
                        body = stringResource(R.string.setup_mic_body),
                        action = stringResource(R.string.allow),
                        onAction = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
                    )
                    SetupRow(
                        done = state.installed.isNotEmpty(),
                        title = stringResource(R.string.setup_packs),
                        body = stringResource(R.string.setup_packs_body),
                        action = stringResource(R.string.languages),
                        onAction = onOpenLanguages,
                    )
                    SetupRow(
                        done = state.setup.keyboardEnabled,
                        title = stringResource(R.string.setup_keyboard),
                        body = stringResource(R.string.setup_keyboard_body),
                        action = stringResource(R.string.enable),
                        onAction = onOpenKeyboardSettings,
                    )
                    SetupRow(
                        done = state.setup.defaultRecognizer,
                        title = stringResource(R.string.setup_recognizer),
                        body = stringResource(R.string.setup_recognizer_body),
                        action = stringResource(R.string.choose),
                        onAction = onOpenVoiceSettings,
                        optional = true,
                    )
                    if (onAddTile != null) {
                        SetupRow(
                            done = state.setup.tileAdded,
                            title = stringResource(R.string.setup_tile),
                            body = stringResource(R.string.setup_tile_body),
                            action = stringResource(R.string.add),
                            onAction = onAddTile,
                            optional = true,
                        )
                    }
                }
            }

            // languages: one entry, the list is its own page
            item(key = "languages") {
                Section {
                    LanguagesEntry(state, onOpenLanguages)
                }
            }

            // performance
            item(key = "perf") {
                Section(title = stringResource(R.string.section_performance)) {
                    SwitchRow(
                        stringResource(R.string.high_accuracy), stringResource(R.string.high_accuracy_body),
                        state.settings.highAccuracy, vm::setHighAccuracy,
                    )
                    SwitchRow(
                        stringResource(R.string.battery_saver), stringResource(R.string.battery_saver_body),
                        state.settings.batterySaver, vm::setBatterySaver,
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Welcome() {
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = MaterialShapes.Cookie9Sided.toShape(),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(96.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(R.drawable.ic_mic), null, Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.welcome_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SetupRow(done: Boolean, title: String, body: String, action: String?, onAction: () -> Unit, optional: Boolean = false) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        leadingContent = {
            AnimatedContent(
                targetState = done,
                transitionSpec = {
                    scaleIn(spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium)).togetherWith(scaleOut())
                },
                label = "done",
            ) { d ->
                Surface(
                    shape = (if (d) MaterialShapes.SoftBurst else MaterialShapes.Circle).toShape(),
                    color = if (d) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.size(36.dp),
                ) {
                    if (d) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
        },
        supportingContent = {
            // the action sits under the text: a trailing button would squeeze long German titles letter by letter
            Column {
                Text(if (optional && !done) "$body ${stringResource(R.string.optional)}" else body)
                AnimatedVisibility(visible = !done && action != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    FilledTonalButton(onClick = onAction, modifier = Modifier.padding(top = 8.dp)) { Text(action.orEmpty()) }
                }
            }
        },
    ) {
        Text(title)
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
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        leadingContent = { Icon(painterResource(R.drawable.ic_translate), null) },
        supportingContent = { Text(summary) },
        trailingContent = { Icon(painterResource(R.drawable.ic_chevron_right), null) },
    ) {
        Text(stringResource(R.string.languages), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SwitchRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit, icon: Int? = null) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        leadingContent = icon?.let { { Icon(painterResource(it), null) } },
        supportingContent = { Text(body) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
    ) {
        Text(title)
    }
}
