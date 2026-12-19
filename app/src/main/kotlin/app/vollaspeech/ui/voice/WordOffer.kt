package app.vollaspeech.ui.voice

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.vollaspeech.R
import kotlinx.coroutines.delay

/** A word just put right, offered for the dictionary. */
class WordOffer(val word: String, val onRemember: () -> Unit, val onDismiss: () -> Unit)

private const val OFFER_MS = 10_000L
private const val SAVED_MS = 1_200L

/** Tap to keep the word; it goes away by itself. */
@Composable
internal fun WordOfferChip(offer: WordOffer, modifier: Modifier = Modifier) {
    var saved by remember(offer) { mutableStateOf(false) }
    LaunchedEffect(offer, saved) {
        delay(if (saved) SAVED_MS else OFFER_MS)
        offer.onDismiss()
    }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = modifier.height(36.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f, fill = false)
                    .clickable(enabled = !saved, role = Role.Button) {
                        saved = true
                        offer.onRemember()
                    }
                    .height(36.dp)
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedContent(saved, label = "saved") {
                    Icon(painterResource(if (it) R.drawable.ic_check else R.drawable.ic_book), null, Modifier.size(18.dp))
                }
                Text(
                    stringResource(R.string.dictionary_remember, offer.word),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            IconButton(onClick = offer.onDismiss, modifier = Modifier.size(36.dp)) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.cancel), Modifier.size(16.dp))
            }
        }
    }
}
