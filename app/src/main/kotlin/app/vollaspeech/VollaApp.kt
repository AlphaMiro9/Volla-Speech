package app.vollaspeech

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.util.Log
import app.vollaspeech.engine.NativeEngine
import app.vollaspeech.engine.Recognizer
import app.vollaspeech.models.ModelRepository
import app.vollaspeech.models.Updater
import app.vollaspeech.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Process-wide singletons (no DI framework needed at this size). */
class VollaApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings by lazy { SettingsRepository(this) }
    val models by lazy { ModelRepository(this, appScope) }
    val updater by lazy { Updater(this, models, settings) }

    override fun onCreate() {
        super.onCreate()
        // keep the periodic update check in step with its settings
        appScope.launch { settings.settings.collect { Updater.schedule(this@VollaApp, it) } }
        appScope.launch { settings.settings.collect { Recognizer.instantText = it.instantText } }
    }

    /**
     * Loads the model the next session will start with, off the main thread, so pressing the microphone is instant.
     * Called when the app, the voice keyboard or the recognizer comes up.
     */
    fun prewarm() {
        appScope.launch(Dispatchers.IO) {
            val cfg = models.engineConfig(settings.current()) ?: return@launch
            try {
                NativeEngine.nativePreload(cfg)
            } catch (e: RuntimeException) {
                // a model that cannot be loaded: the session that needs it says so
                Log.w("VollaApp", "preload failed", e)
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // in the background and memory is tight: give the ~50 MB per loaded model back
        @Suppress("DEPRECATION")
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) NativeEngine.nativeTrim()
    }
}

val Context.vollaApp: VollaApp get() = applicationContext as VollaApp
