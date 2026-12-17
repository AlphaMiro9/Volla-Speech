package app.vollaspeech.ui.main

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vollaspeech.R
import app.vollaspeech.models.PackState
import app.vollaspeech.models.Updater
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.OutlinedTextField
import app.vollaspeech.ui.failureText
import app.vollaspeech.ui.voice.languageName
import java.util.Locale

/**
 * Every language in one list, the way language pickers on phones work: downloaded ones on top with "Select",
 * the rest with their download size and "Download". A check marks what recognition uses.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LanguagesScreen(vm: MainViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val locale = LocalLocale.current.platformLocale
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }

    var query by rememberSaveable { mutableStateOf("") }
    val updateStatus by vm.updateStatus.collectAsStateWithLifecycle()
    val updating = updateStatus is Updater.Status.Checking || updateStatus is Updater.Status.Updating
    val rows = remember(state.languages, locale, query) {
        val q = query.trim()
        val named = state.languages.map { it to languageName(it.code, locale) }
            // found by its name in the UI language, its own name ("Deutsch") or its code
            .filter { (row, name) ->
                q.isEmpty() || name.contains(q, ignoreCase = true) || row.code.startsWith(q, ignoreCase = true) ||
                    languageName(row.code, Locale.forLanguageTag(row.code.substringBefore('_'))).contains(q, ignoreCase = true)
            }
        val (installed, available) = named.partition { (row, _) -> row.installed }
        (installed.sortedBy { (r, n) -> vm.sortKey(r, n) } + available.sortedBy { (r, n) -> vm.sortKey(r, n) })
    }
    val showAuto = query.isBlank()
    val count = rows.size + if (showAuto) 1 else 0
    val offset = if (showAuto) 1 else 0

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.languages)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back)) }
                },
                actions = {
                    // updates for the downloaded language packs
                    IconButton(onClick = { vm.checkUpdates() }, enabled = !updating) {
                        if (updating) {
                            CircularWavyProgressIndicator(modifier = Modifier.size(24.dp))
                        } else {
                            Icon(painterResource(R.drawable.ic_refresh), stringResource(R.string.update_models))
                        }
                    }
                },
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
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.search_languages)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        { IconButton(onClick = { query = "" }) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear)) } }
                    } else {
                        null
                    },
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                )
            }
            if (showAuto) item(key = "auto") {
                GroupRow(
                    title = stringResource(R.string.auto_detect),
                    subtitle = stringResource(R.string.auto_detect_all_body),
                    shape = groupShape(0, count),
                    onClick = vm::useAutoDetect,
                    trailing = { Check(visible = state.settings.autoDetect) },
                )
            }
            itemsIndexed(rows, key = { _, (row, _) -> row.code }) { i, (row, name) ->
                LanguageItem(
                    row = row,
                    name = name,
                    locale = locale,
                    shape = groupShape(i + offset, count),
                    onSelect = { vm.selectLanguage(row.code) },
                    onDownload = { vm.download(row.pack.id) },
                    onCancel = { vm.cancelDownload(row.pack.id) },
                    onLongPress = { deleting = row.code },
                    modifier = Modifier.animateItem(),
                )
            }
            if (state.installed.isNotEmpty()) {
                item(key = "hint") {
                    Text(
                        stringResource(R.string.long_press_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }

    deleting?.let { code ->
        val row = state.languages.firstOrNull { it.code == code && it.installed }
        if (row == null) {
            deleting = null
        } else {
            val packNames = row.pack.languages.joinToString(", ") { languageName(it, locale) }
            AlertDialog(
                onDismissRequest = { deleting = null },
                icon = { Icon(painterResource(R.drawable.ic_delete), null) },
                title = { Text(stringResource(R.string.delete_language_title, languageName(code, locale))) },
                text = { Text(stringResource(R.string.delete_language_body, packNames, megabytes(row.pack.file.size, locale))) },
                confirmButton = {
                    TextButton(onClick = { vm.delete(row.pack.id); deleting = null }) { Text(stringResource(R.string.delete)) }
                },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LanguageItem(
    row: LanguageRow,
    name: String,
    locale: Locale,
    shape: Shape,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val busy = row.state is PackState.Downloading || row.state == PackState.Installing
    val others = row.pack.languages.filter { it != row.code }.joinToString(", ") { languageName(it, locale) }
    val size = stringResource(R.string.size_mb_decimal, megabytes(row.pack.file.size, locale))
    val subtitle = when {
        row.installed -> stringResource(R.string.downloaded)
        row.state is PackState.Downloading -> stringResource(R.string.downloading, (row.state.progress * 100).toInt())
        row.state == PackState.Installing -> stringResource(R.string.installing)
        row.state is PackState.Failed -> failureText(R.string.failed, row.state.reason)
        others.isNotEmpty() -> stringResource(R.string.with_others, size, others)
        else -> size
    }
    GroupRow(
        title = name,
        subtitle = subtitle,
        shape = shape,
        modifier = modifier,
        onClick = when {
            row.installed -> onSelect
            busy -> null
            else -> onDownload
        },
        onLongClick = if (row.installed) onLongPress else null,
        trailing = {
            AnimatedContent(
                targetState = when {
                    row.installed && row.selected -> 0
                    row.installed -> 1
                    busy -> 2
                    else -> 3
                },
                transitionSpec = { scaleIn(spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium)).togetherWith(scaleOut()) },
                contentAlignment = Alignment.CenterEnd,
                label = "langAction",
            ) { s ->
                when (s) {
                    0 -> Check(visible = true)
                    1 -> SmallButton(stringResource(R.string.choose), onSelect)
                    2 -> IconButton(onClick = onCancel, shapes = IconButtonDefaults.shapes()) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.cancel))
                    }
                    else -> SmallButton(stringResource(R.string.download), onDownload)
                }
            }
        },
        below = {
            AnimatedVisibility(visible = busy, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                val progress = (row.state as? PackState.Downloading)?.progress ?: 1f
                LinearWavyProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
            }
        },
    )
}

/** A list row in a grouped card: large corners at the ends of the group, small ones in between. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupRow(
    title: String,
    subtitle: String,
    shape: Shape,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
    below: @Composable () -> Unit = {},
) {
    val haptics = LocalHapticFeedback.current
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Column(
            Modifier
                .combinedClickable(
                    enabled = onClick != null || onLongClick != null,
                    onClick = { onClick?.invoke() },
                    onLongClick = onLongClick?.let { l -> { haptics.performHapticFeedback(HapticFeedbackType.LongPress); l() } },
                )
                .heightIn(min = 72.dp)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                trailing()
            }
            below()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SmallButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier.height(40.dp),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
private fun Check(visible: Boolean) {
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = visible,
            enter = scaleIn(spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium)) + fadeIn(),
            exit = scaleOut() + fadeOut(),
        ) {
            Icon(painterResource(R.drawable.ic_check), null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun groupShape(index: Int, count: Int): Shape {
    val big = 24.dp
    val small = 6.dp
    return RoundedCornerShape(
        topStart = if (index == 0) big else small,
        topEnd = if (index == 0) big else small,
        bottomStart = if (index == count - 1) big else small,
        bottomEnd = if (index == count - 1) big else small,
    )
}

/** 32_274_593 -> "32,3" (in the UI locale). */
internal fun megabytes(bytes: Long, locale: Locale): String = String.format(locale, "%.1f", bytes / 1_000_000.0)
