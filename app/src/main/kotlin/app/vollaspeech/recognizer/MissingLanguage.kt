package app.vollaspeech.recognizer

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vollaspeech.R
import app.vollaspeech.models.Catalog
import app.vollaspeech.models.PackState
import app.vollaspeech.ui.failureText
import app.vollaspeech.ui.main.megabytes
import app.vollaspeech.ui.voice.languageName
import app.vollaspeech.vollaApp

/**
 * The app asked for a language whose model is not on the device. Nothing listens until its pack is downloaded
 * ([onReady]) or another language is picked ([onPick], null: detect automatically).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MissingLanguage(
    tag: String,
    onReady: () -> Unit,
    onPick: (String?) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val app = LocalContext.current.vollaApp
    val locale = LocalLocale.current.platformLocale
    val base = Catalog.baseLanguage(tag)
    val name = languageName(base, locale)
    val pack = Catalog.suggestedFor(base)
    val states by app.models.states.collectAsStateWithLifecycle()
    val installed by app.models.installed.collectAsStateWithLifecycle()
    val st = pack?.let { states[it.id] } ?: PackState.Available
    LaunchedEffect(st) { if (st is PackState.Installed) onReady() }

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(72.dp)) {
            Surface(shape = MaterialShapes.Cookie9Sided.toShape(), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(72.dp)) {}
            Icon(painterResource(R.drawable.ic_download), null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.lang_missing_title, name), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(if (pack != null) R.string.lang_missing_body else R.string.lang_unsupported_body, name),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        if (pack != null) {
            AnimatedContent(targetState = st is PackState.Downloading || st == PackState.Installing, label = "dl") { busy ->
                if (busy) {
                    val p = (st as? PackState.Downloading)?.progress
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        LinearWavyProgressIndicator(progress = { p ?: 1f }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        Text(
                            if (p != null) stringResource(R.string.downloading, (p * 100).toInt()) else stringResource(R.string.installing),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = { app.models.cancel(pack.id) }) { Text(stringResource(R.string.cancel)) }
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        if (st is PackState.Failed) {
                            Text(
                                failureText(R.string.failed, st.reason),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        Button(
                            onClick = { app.models.download(pack.id) },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        ) {
                            Text(stringResource(R.string.download_size, name, megabytes(pack.file.size, locale)))
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val options = installed.flatMap { it.languages }.distinct()
            if (options.isNotEmpty()) {
                Box {
                    var open by remember { mutableStateOf(false) }
                    OutlinedButton(onClick = { open = true }) { Text(stringResource(R.string.onb_lang_other)) }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.large) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.auto_detect)) }, onClick = { open = false; onPick(null) })
                        options.sortedBy { languageName(it, locale) }.forEach { code ->
                            DropdownMenuItem(text = { Text(languageName(code, locale)) }, onClick = { open = false; onPick(code) })
                        }
                    }
                }
            }
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        }
    }
}
