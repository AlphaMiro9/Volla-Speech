package app.vollaspeech.captions

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import app.vollaspeech.R
import app.vollaspeech.engine.MicRecorder
import app.vollaspeech.vollaApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Live subtitles: hears what other apps play and recognizes it. Needs the system's consent to a recording, of which only
 * the sound is taken; apps can refuse to be recorded, and then there is nothing to hear.
 */
class CaptionsService : Service() {

    data class State(val lines: CaptionLines = CaptionLines(), val lang: String = "", val failed: Boolean = false)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var projection: MediaProjection? = null
    private var recorder: MicRecorder? = null
    private var listener: CaptionListener? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        val consent = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_CONSENT, Intent::class.java) }
        val p = consent?.let { getSystemService(MediaProjectionManager::class.java).getMediaProjection(RESULT_OK, it) }
        if (p == null || projection != null) {
            if (projection == null) stopSelf()
            return START_NOT_STICKY
        }
        projection = p
        // the user ends it from the status bar, or the screen is locked
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = stopSelf()
        }, Handler(Looper.getMainLooper()))
        _state.value = State()
        scope.launch {
            // whatever language is set for dictation: videos speak their own
            val settings = vollaApp.settings.current().copy(autoDetect = true)
            val config = vollaApp.models.engineConfig(settings) ?: return@launch stopSelf()
            vollaApp.prewarm(config) // ready before the first word, not loading during it
            listen(p, config)
        }
        return START_NOT_STICKY
    }

    private fun listen(projection: MediaProjection, config: String) {
        val captions = CaptionListener(config) { lines, lang -> _state.update { it?.copy(lines = lines, lang = lang) } }
        listener = captions
        val audio = MicRecorder(captions::onAudio, source = { playback(projection) }, patienceMs = null) { e ->
            Log.w(TAG, "captions failed", e)
            _state.update { it?.copy(failed = true) }
        }
        recorder = audio
        if (!audio.start(this)) _state.update { it?.copy(failed = true) }
    }

    /** What other apps play, of every kind they may be recorded with. */
    @android.annotation.SuppressLint("MissingPermission") // checked by MicRecorder.start
    private fun playback(projection: MediaProjection): AudioRecord {
        val what = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .excludeUid(Process.myUid())
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(MicRecorder.SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        return AudioRecord.Builder()
            .setAudioPlaybackCaptureConfig(what)
            .setAudioFormat(format)
            .setBufferSizeInBytes(MicRecorder.SAMPLE_RATE * 2 * 2) // two seconds
            .build()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.captions), NotificationManager.IMPORTANCE_LOW),
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_captions)
            .setContentTitle(getString(R.string.captions))
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        recorder?.stop()
        listener?.close()
        projection?.stop()
        _state.value = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "Captions"
        private const val CHANNEL = "captions"
        private const val NOTIFICATION = 1
        private const val EXTRA_CONSENT = "consent"
        private const val RESULT_OK = android.app.Activity.RESULT_OK

        private val _state = MutableStateFlow<State?>(null)
        /** Null while subtitles are off. */
        val state: StateFlow<State?> = _state.asStateFlow()

        /** [consent]: the system's answer to [MediaProjectionManager.createScreenCaptureIntent]; good for one start. */
        fun start(context: Context, consent: Intent) =
            ContextCompat.startForegroundService(context, Intent(context, CaptionsService::class.java).putExtra(EXTRA_CONSENT, consent))
    }
}
