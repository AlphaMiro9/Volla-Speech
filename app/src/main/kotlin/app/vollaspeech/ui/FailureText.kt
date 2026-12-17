package app.vollaspeech.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.vollaspeech.R

/**
 * What to say about a failed download or check: [message] with the [reason], or a friendly word if GitHub only wants
 * some patience. It answers 403 or 429 once an internet connection has asked too often (60 times an hour).
 */
@Composable
fun failureText(@StringRes message: Int, reason: String): String =
    if (reason == "HTTP 403" || reason == "HTTP 429") stringResource(R.string.server_busy) else stringResource(message, reason)
