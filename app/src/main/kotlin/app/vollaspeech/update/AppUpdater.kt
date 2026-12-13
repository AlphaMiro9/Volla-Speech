package app.vollaspeech.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Updates the app from its GitHub release, when no store does: asks for the permission to install, downloads the APK,
 * checks it and hands it to the system, which asks the user once more. Only ever started by a tap.
 */
object AppUpdater {
    sealed interface State {
        data object Idle : State

        /** The user has to allow this app to install updates first. */
        data object NeedsPermission : State
        data class Downloading(val progress: Float) : State
        data object Installing : State

        /** The system wants to ask: [question] is its dialog, [asked] whether it was shown already. */
        data class Confirm(val question: Intent, val asked: Boolean = false) : State
        data class Failed(val reason: String) : State
    }

    private const val API = "https://api.github.com/repos/AlphaMiro9/Volla-Speech/releases/latest"
    private const val WANTED = "wanted_at"
    private const val WANTED_MS = 10 * 60 * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private fun prefs(context: Context) = context.getSharedPreferences("app_update", Context.MODE_PRIVATE)

    fun start(context: Context) {
        val app = context.applicationContext
        if (!app.packageManager.canRequestPackageInstalls()) {
            _state.value = State.NeedsPermission
            return
        }
        prefs(app).edit { remove(WANTED) }
        if (job?.isActive == true) return
        job = scope.launch {
            val apk = File(app.cacheDir, "update.apk")
            try {
                _state.value = State.Downloading(0f)
                val release = release(text(API))
                download(release, apk) { _state.value = State.Downloading(it) }
                _state.value = State.Installing
                check(app, apk)
                install(app, apk)
            } catch (e: CancellationException) {
                _state.value = State.Idle
                throw e
            } catch (e: Exception) {
                _state.value = State.Failed(e.message ?: e.javaClass.simpleName)
            } finally {
                apk.delete()
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    /** The settings page with the permission. Android may end the app when it is given, so the wish is written down. */
    fun permissionPage(context: Context): Intent {
        prefs(context).edit { putLong(WANTED, System.currentTimeMillis()) }
        return Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
    }

    /** Back from that page: goes on if the permission is there now. */
    fun resume(context: Context) {
        val since = System.currentTimeMillis() - prefs(context).getLong(WANTED, 0)
        if (since in 0..WANTED_MS && context.packageManager.canRequestPackageInstalls()) start(context)
    }

    /** The system's dialog was shown; it answers through [InstallResult], but not always when it is just left. */
    fun asked(confirm: State.Confirm) {
        _state.value = confirm.copy(asked = true)
    }

    internal class Release(val url: String, val size: Long, val sha256: String)

    /** The APK in GitHub's answer. Without a checksum there is no update. */
    internal fun release(answer: String): Release {
        val assets = JSONObject(answer).getJSONArray("assets")
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") }
            ?: throw IOException("no APK in the release")
        val digest = apk.optString("digest")
        if (!digest.startsWith("sha256:")) throw IOException("no checksum in the release")
        return Release(apk.getString("browser_download_url"), apk.getLong("size"), digest.removePrefix("sha256:").lowercase())
    }

    private fun connect(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "VollaSpeech")
    }

    private fun text(url: String): String {
        val conn = connect(url)
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun download(release: Release, target: File, onProgress: (Float) -> Unit) {
        val conn = connect(release.url)
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${conn.responseCode}")
            val sha = MessageDigest.getInstance("SHA-256")
            var have = 0L
            conn.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        sha.update(buf, 0, n)
                        have += n
                        if (have > release.size) throw IOException("the download is larger than announced")
                        onProgress(have.toFloat() / release.size)
                    }
                }
            }
            if (have != release.size) throw IOException("incomplete download ($have of ${release.size} bytes)")
            if (sha.digest().joinToString("") { "%02x".format(it) } != release.sha256) throw IOException("wrong checksum")
        } finally {
            conn.disconnect()
        }
    }

    /** Says clearly what the system would refuse with a code only: another app, an old version, another key. */
    private fun check(context: Context, apk: File) {
        val packages = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val new = packages.getPackageArchiveInfo(apk.path, flags) ?: throw IOException("not a valid APK")
        val own = packages.getPackageInfo(context.packageName, flags)
        if (new.packageName != own.packageName) throw IOException("the APK is another app")
        if (PackageInfoCompat.getLongVersionCode(new) <= PackageInfoCompat.getLongVersionCode(own)) {
            throw IOException("the APK is not newer")
        }
        val newKeys = new.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        // not every Android version reads the key from a file: then the system's own check has to do
        if (newKeys.isNotEmpty() && newKeys != own.signingInfo?.apkContentsSigners?.toSet()) {
            throw IOException("the APK is signed with another key")
        }
    }

    private fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        // left over from an update the user did not confirm
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                // the system fills in its answer, so the intent must be mutable
                val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val answer = PendingIntent.getBroadcast(
                    context, id, Intent(context, InstallResult::class.java), PendingIntent.FLAG_UPDATE_CURRENT or mutable,
                )
                session.commit(answer.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    internal fun onResult(answer: Intent) {
        val status = answer.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        _state.value = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                IntentCompat.getParcelableExtra(answer, Intent.EXTRA_INTENT, Intent::class.java)?.let { State.Confirm(it) }
                    ?: State.Failed("no answer from the system")
            // after a success Android ends the app anyway; the user said no: the offer stays
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> State.Idle
            else -> State.Failed(answer.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "code $status")
        }
    }
}

/** The system's answers to an installation. */
class InstallResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = AppUpdater.onResult(intent)
}
