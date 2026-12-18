package app.vollaspeech.ui.main

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vollaspeech.R
import app.vollaspeech.models.Updater
import app.vollaspeech.ui.failureText
import app.vollaspeech.update.AppUpdateCard

/** Update choices for the automatic check, in days; 0 is off. */
private val INTERVALS = listOf(0, 1, 7, 14, 30)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onAction: (Extra) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val status by vm.updateStatus.collectAsStateWithLifecycle()
    val lastCheck by vm.lastUpdateCheck.collectAsStateWithLifecycle()
    val release by vm.appRelease.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back)) }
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "setup") {
                Group(stringResource(R.string.settings_setup)) {
                    Extra.entries.filter { it != Extra.Tile || state.tileSupported }.forEach { extra ->
                        ExtraRow(extra, done = state.isDone(extra), onAction = { onAction(extra) }, onDismiss = null)
                    }
                }
            }
            item(key = "keyboard") {
                Group(stringResource(R.string.settings_keyboard)) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        supportingContent = { Text(stringResource(R.string.emoji_key_body)) },
                        trailingContent = {
                            Switch(checked = state.settings.emojiKey, onCheckedChange = { vm.setEmojiKey(it) })
                        },
                    ) { Text(stringResource(R.string.emoji_key)) }
                    // temporary, for comparing how fast text shows
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        supportingContent = {
                            Column {
                                Text(stringResource(R.string.text_pace_body))
                                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                    val labels = listOf(
                                        R.string.text_pace_settled,
                                        R.string.text_pace_instant,
                                        R.string.text_pace_draft,
                                    )
                                    app.vollaspeech.engine.TextPace.entries.forEachIndexed { i, pace ->
                                        SegmentedButton(
                                            selected = state.settings.textPace == pace,
                                            onClick = { vm.setTextPace(pace) },
                                            shape = SegmentedButtonDefaults.itemShape(i, app.vollaspeech.engine.TextPace.entries.size),
                                        ) { Text(stringResource(labels[i])) }
                                    }
                                }
                            }
                        },
                    ) { Text(stringResource(R.string.text_pace)) }
                }
            }
            item(key = "updates") {
                Group(stringResource(R.string.settings_updates)) {
                    IntervalRow(state.settings.updateIntervalDays, vm::setUpdateInterval)
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        supportingContent = { Text(stringResource(R.string.update_mobile_body)) },
                        trailingContent = {
                            Switch(checked = state.settings.updateOnMobile, onCheckedChange = { vm.setUpdateOnMobile(it) })
                        },
                    ) { Text(stringResource(R.string.update_mobile)) }
                    // not "everything is up to date" next to a new app version
                    val shown = if (release != null && status == Updater.Status.UpToDate(0)) Updater.Status.Idle else status
                    CheckNowRow(shown, lastCheck, onCheck = { vm.checkUpdates() })
                    release?.let { AppUpdateCard(it.version, Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) }
                }
            }
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            content()
        }
    }
}

@Composable
private fun intervalLabel(days: Int): String =
    stringResource(
        when (days) {
            0 -> R.string.update_off
            1 -> R.string.update_daily
            7 -> R.string.update_weekly
            14 -> R.string.update_biweekly
            else -> R.string.update_monthly
        },
    )

@Composable
private fun IntervalRow(days: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ListItem(
            modifier = Modifier.clickable { open = true },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            supportingContent = { Text(intervalLabel(days)) },
            trailingContent = {
                Icon(painterResource(R.drawable.ic_chevron_right), null)
            },
        ) { Text(stringResource(R.string.update_auto)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.large) {
            INTERVALS.forEach { d ->
                DropdownMenuItem(
                    text = { Text(intervalLabel(d)) },
                    trailingIcon = if (d == days) {
                        { Icon(painterResource(R.drawable.ic_check), null, tint = MaterialTheme.colorScheme.primary) }
                    } else {
                        null
                    },
                    onClick = {
                        open = false
                        onChange(d)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CheckNowRow(status: Updater.Status, lastCheck: Long, onCheck: () -> Unit) {
    val busy = status is Updater.Status.Checking || status is Updater.Status.Updating
    val text = when (status) {
        Updater.Status.Checking -> stringResource(R.string.update_checking)
        is Updater.Status.Updating -> stringResource(R.string.update_running, status.done + 1, status.total)
        is Updater.Status.UpToDate ->
            if (status.updated == 0) stringResource(R.string.update_none) else stringResource(R.string.update_done, status.updated)
        is Updater.Status.Waiting -> stringResource(R.string.update_waiting, status.count)
        is Updater.Status.Failed -> failureText(R.string.update_failed, status.reason)
        Updater.Status.Idle ->
            if (lastCheck == 0L) {
                stringResource(R.string.update_never)
            } else {
                stringResource(R.string.update_last, DateUtils.getRelativeTimeSpanString(lastCheck).toString())
            }
    }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        supportingContent = {
            Column {
                Text(text)
                AnimatedVisibility(busy) {
                    val p = (status as? Updater.Status.Updating)?.let { (it.done + 0.5f) / it.total }
                    if (p != null) {
                        LinearWavyProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    } else {
                        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                }
                Row(Modifier.padding(top = 8.dp)) {
                    FilledTonalButton(onClick = onCheck, enabled = !busy) { Text(stringResource(R.string.update_now)) }
                }
            }
        },
    ) { Text(stringResource(R.string.update_models)) }
}
