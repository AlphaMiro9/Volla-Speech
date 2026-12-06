package app.vollaspeech.recognizer

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.vollaspeech.R
import app.vollaspeech.engine.Recognizer
import app.vollaspeech.ui.main.MainActivity
import app.vollaspeech.ui.theme.VollaTheme
import app.vollaspeech.ui.voice.VoicePanel
import app.vollaspeech.vollaApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Answers `RecognizerIntent.ACTION_RECOGNIZE_SPEECH`: a sheet slides up over the calling app, listens right away,
 * ends by itself when the speaker is done (or on a tap) and returns the text.
 */
class RecognizeActivity : ComponentActivity() {

    private lateinit var recognizer: Recognizer
    private var sheetVisible by mutableStateOf(false)

    /** Opened from the assist gesture or the Quick Settings tile: nobody waits for a result, so copy it. */
    private val toClipboard: Boolean get() = intent.getBooleanExtra(EXTRA_TO_CLIPBOARD, false)

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) listen() else finishWith(null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        recognizer = Recognizer(this)
        val prompt = intent.getStringExtra(RecognizerIntent.EXTRA_PROMPT)

        setContent {
            VollaTheme {
                val state by recognizer.state.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) { sheetVisible = true }
                Box(
                    Modifier.fillMaxSize().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { cancel() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    AnimatedVisibility(
                        visible = sheetVisible,
                        enter = slideInVertically(spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(),
                        exit = slideOutVertically { it } + fadeOut(),
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {},
                            shape = MaterialTheme.shapes.extraLarge.copy(
                                bottomStart = MaterialTheme.shapes.extraSmall.bottomStart,
                                bottomEnd = MaterialTheme.shapes.extraSmall.bottomEnd,
                            ),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            tonalElevation = 6.dp,
                        ) {
                            VoicePanel(
                                state = state,
                                prompt = prompt,
                                onOrbClick = { window.decorView.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP); done() },
                                modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(vertical = 20.dp),
                                leading = {
                                    if (toClipboard) {
                                        SheetButton(R.drawable.ic_close, R.string.cancel, ::cancel)
                                    } else {
                                        SheetButton(R.drawable.ic_keyboard, R.string.back_to_keyboard, ::cancel)
                                    }
                                },
                                trailing = {
                                    SheetButton(R.drawable.ic_check, R.string.done, ::done, filled = true)
                                },
                            )
                        }
                    }
                }
            }
        }

        when {
            vollaApp.models.installed.value.isEmpty() -> {
                startActivity(Intent(this, MainActivity::class.java))
                finishWith(null)
            }
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> listen()
            else -> permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun listen() {
        val app = vollaApp
        lifecycleScope.launch {
            val config = app.models.engineConfig(app.settings.current(), intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
                ?: return@launch finishWith(null)
            recognizer.start(config, Recognizer.Endpointing.Utterance) { lifecycleScope.launch { done() } }
        }
    }

    private fun done() {
        lifecycleScope.launch {
            val t = recognizer.stop()
            vollaApp.settings.rememberLanguage(t.lang)
            delay(260) // let the check mark land
            finishWith(t.text.trim().ifEmpty { null })
        }
    }

    private fun cancel() {
        recognizer.cancel()
        finishWith(null)
    }

    private fun finishWith(text: String?) {
        if (text != null && toClipboard) {
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
            // Android 13+ confirms clipboard writes itself
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
        }
        if (text != null) {
            val results = arrayListOf(text)
            setResult(
                Activity.RESULT_OK,
                Intent()
                    .putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, results)
                    .putExtra(RecognizerIntent.EXTRA_CONFIDENCE_SCORES, floatArrayOf(1f)),
            )
        } else {
            setResult(Activity.RESULT_CANCELED)
        }
        sheetVisible = false
        lifecycleScope.launch {
            delay(220)
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        const val EXTRA_TO_CLIPBOARD = "app.vollaspeech.extra.TO_CLIPBOARD"
    }

    override fun onStop() {
        super.onStop()
        if (!isFinishing && recognizer.isActive) cancel()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@androidx.compose.runtime.Composable
private fun SheetButton(icon: Int, label: Int, onClick: () -> Unit, filled: Boolean = false) {
    val content: @androidx.compose.runtime.Composable () -> Unit = {
        Icon(painterResource(icon), stringResource(label), Modifier.size(26.dp))
    }
    if (filled) {
        FilledIconButton(onClick = onClick, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(60.dp), content = content)
    } else {
        FilledTonalIconButton(onClick = onClick, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(60.dp), content = content)
    }
}
