package app.vollaspeech.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withStateAtLeast
import app.vollaspeech.R
import app.vollaspeech.ui.failureText
import app.vollaspeech.update.AppUpdater.State

/** A newer version is there: to the store that installed the app, or download and install it right here. */
@Composable
fun AppUpdateCard(version: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val source = remember { UpdateSource.of(context) }
    val state by AppUpdater.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(source) {
        if (source == UpdateSource.GitHub) AppUpdater.resume(context)
        onPauseOrDispose {}
    }
    // the system's dialog opens by itself, as soon as the app is in front
    val lifecycle = LocalLifecycleOwner.current
    (state as? State.Confirm)?.takeIf { !it.asked }?.let { confirm ->
        LaunchedEffect(confirm) {
            lifecycle.lifecycle.withStateAtLeast(Lifecycle.State.RESUMED) {
                AppUpdater.asked(confirm)
                context.open(confirm.question)
            }
        }
    }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(painterResource(R.drawable.ic_download), null)
            Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.app_update_available, version), style = MaterialTheme.typography.titleMedium)
                if (source is UpdateSource.Store) {
                    Button(onClick = { context.open(UpdateSource.page(context, source)) }) {
                        Text(stringResource(R.string.app_update_open_store, source.name))
                    }
                } else {
                    GitHubUpdate(state, context)
                }
            }
        }
    }
}

@Composable
private fun GitHubUpdate(state: State, context: Context) {
    when (state) {
        State.Idle -> Button(onClick = { AppUpdater.start(context) }) { Text(stringResource(R.string.app_update_install)) }
        State.NeedsPermission -> {
            Text(stringResource(R.string.app_update_permission))
            Button(onClick = { context.open(AppUpdater.permissionPage(context)) }) { Text(stringResource(R.string.allow)) }
        }
        is State.Downloading -> {
            Text(stringResource(R.string.downloading, (state.progress * 100).toInt()))
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceContainerLow)
            TextButton(onClick = AppUpdater::cancel) { Text(stringResource(R.string.cancel)) }
        }
        is State.Confirm -> Button(onClick = { context.open(state.question) }) { Text(stringResource(R.string.app_update_install)) }
        State.Installing -> {
            Text(stringResource(R.string.installing))
            LinearProgressIndicator(Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceContainerLow)
        }
        is State.Failed -> {
            Text(failureText(R.string.failed, state.reason))
            Button(onClick = { AppUpdater.start(context) }) { Text(stringResource(R.string.retry)) }
        }
    }
}

private fun Context.open(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // nothing on this phone opens it: the card stays
    }
}
