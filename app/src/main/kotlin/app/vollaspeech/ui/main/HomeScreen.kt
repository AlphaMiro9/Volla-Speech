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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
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
import app.vollaspeech.models.Catalog
import app.vollaspeech.models.PackState
import app.vollaspeech.ui.voice.VoicePanel
import app.vollaspeech.ui.voice.languageName

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(vm: MainViewModel, onOpenKeyboardSettings: () -> Unit, onOpenVoiceSettings: () -> Unit) {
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
                        action = null,
                        onAction = {},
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
                }
            }

            // language
            if (state.installedLanguages.isNotEmpty()) {
                item(key = "language") { LanguageSection(state, vm) }
            }

            // packs
            item(key = "packsHeader") {
                Text(
                    stringResource(R.string.section_packs),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 8.dp, top = 12.dp),
                )
            }
            items(state.packs, key = { it.first.id }) { (pack, packState) ->
                PackRow(
                    pack = pack,
                    state = packState,
                    suggested = pack.id == state.suggestedPack,
                    onDownload = { vm.download(pack.id) },
                    onCancel = { vm.cancelDownload(pack.id) },
                    onDelete = { vm.delete(pack.id) },
                    modifier = Modifier.animateItem(),
                )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguageSection(state: HomeState, vm: MainViewModel) {
    val settings = state.settings
    val langs = state.installedLanguages
    Section(title = stringResource(R.string.section_language)) {
        SwitchRow(
            stringResource(R.string.auto_detect), stringResource(R.string.auto_detect_body),
            settings.autoDetect, vm::setAutoDetect, icon = R.drawable.ic_auto,
        )
        Text(
            stringResource(if (settings.autoDetect) R.string.auto_languages else R.string.fixed_language),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        FlowRow(
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val fixed = settings.fixedLanguage.takeIf { it in langs } ?: settings.lastLanguage.takeIf { it in langs } ?: langs.first()
            langs.forEach { code ->
                val selected = if (settings.autoDetect) settings.autoLanguages.isEmpty() || code in settings.autoLanguages else code == fixed
                FilterChip(
                    selected = selected,
                    onClick = { if (settings.autoDetect) vm.toggleAutoLanguage(code) else vm.setFixedLanguage(code) },
                    label = { Text(languageName(code, LocalLocale.current.platformLocale)) },
                    leadingIcon = if (selected) {
                        { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(FilterChipDefaults.IconSize)) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PackRow(
    pack: Catalog.Pack,
    state: PackState,
    suggested: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    val installed = state is PackState.Installed
    Surface(
        shape = RoundedCornerShape(if (installed) 28.dp else 20.dp),
        color = if (installed) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                supportingContent = {
                    Text(
                        when (state) {
                            is PackState.Downloading -> stringResource(R.string.downloading, (state.progress * 100).toInt())
                            PackState.Installing -> stringResource(R.string.installing)
                            is PackState.Failed -> stringResource(R.string.failed, state.reason)
                            is PackState.Installed -> stringResource(R.string.installed_offline)
                            PackState.Available -> stringResource(R.string.size_mb, pack.file.size / 1_000_000)
                        },
                    )
                },
                trailingContent = {
                    AnimatedContent(
                        targetState = when (state) {
                            is PackState.Downloading, PackState.Installing -> 1
                            is PackState.Installed -> 2
                            else -> 0
                        },
                        transitionSpec = {
                            scaleIn(spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium)).togetherWith(scaleOut())
                        },
                        label = "packAction",
                    ) { s ->
                        when (s) {
                            1 -> IconButton(onClick = onCancel, shapes = IconButtonDefaults.shapes()) {
                                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.cancel))
                            }
                            2 -> IconButton(onClick = onDelete, shapes = IconButtonDefaults.shapes()) {
                                Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.delete))
                            }
                            else -> FilledTonalIconButton(onClick = onDownload, shapes = IconButtonDefaults.shapes()) {
                                Icon(painterResource(R.drawable.ic_download), stringResource(R.string.download))
                            }
                        }
                    }
                },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(pack.languages.joinToString(" · ") { languageName(it, locale) })
                    if (suggested && !installed) {
                        Spacer(Modifier.width(8.dp))
                        Badge(containerColor = MaterialTheme.colorScheme.tertiary) {
                            Text(stringResource(R.string.recommended), Modifier.padding(horizontal = 4.dp))
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = state is PackState.Downloading || state == PackState.Installing,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                val progress = (state as? PackState.Downloading)?.progress ?: 1f
                LinearWavyProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                )
            }
        }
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
