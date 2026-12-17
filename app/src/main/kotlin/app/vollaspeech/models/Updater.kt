package app.vollaspeech.models

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import androidx.core.content.pm.PackageInfoCompat
import app.vollaspeech.settings.Settings
import app.vollaspeech.settings.SettingsRepository
import app.vollaspeech.update.UpdateSource
import app.vollaspeech.vollaApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Keeps the language packs current: asks GitHub for the newest tinyasr files, and installs every newer version of
 * a file that is on the device by itself (each one verified, and swapped in only if this app can load it).
 * New language packs join the list of languages. Runs on a schedule (by default monthly) and on request.
 */
class Updater(
    private val context: Context,
    private val models: ModelRepository,
    private val settings: SettingsRepository,
) {
    sealed interface Status {
        data object Idle : Status
        data object Checking : Status
        data class Updating(val done: Int, val total: Int) : Status
        data class UpToDate(val updated: Int) : Status
        /** Updates were found but wait for Wi-Fi. */
        data class Waiting(val count: Int) : Status
        data class Failed(val reason: String) : Status
    }

    /** A newer app release. */
    data class AppRelease(val version: String, val url: String)

    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val lock = Mutex()

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _lastCheck = MutableStateFlow(prefs.getLong(LAST_CHECK, 0L))
    val lastCheck: StateFlow<Long> = _lastCheck.asStateFlow()

    private val _appRelease = MutableStateFlow(readRelease())
    val appRelease: StateFlow<AppRelease?> = _appRelease.asStateFlow()

    /** Checks now; [manual]: the user asked, so updates download on any network. */
    suspend fun check(manual: Boolean) {
        if (!lock.tryLock()) return
        try {
            _status.value = Status.Checking
            withContext(Dispatchers.IO) {
                val app = runCatching { checkApp() }
                val packs = checkModels(manual, settings.current())
                // "up to date" would be wrong if nobody could say so for the app
                if (manual && packs == Status.UpToDate(0)) app.getOrThrow()
                _status.value = packs
            }
            val now = System.currentTimeMillis()
            prefs.edit().putLong(LAST_CHECK, now).apply()
            _lastCheck.value = now
        } catch (e: kotlinx.coroutines.CancellationException) {
            _status.value = Status.Idle
            throw e
        } catch (e: Exception) {
            // offline, GitHub rate limit, an unexpected answer: try again next time
            _status.value = Status.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            lock.unlock()
        }
    }

    /** Checks if the interval has passed since the last check (e.g. when the app opens and the job was late). */
    suspend fun checkIfDue() {
        val days = settings.current().updateIntervalDays
        if (days <= 0) return
        if (System.currentTimeMillis() - _lastCheck.value < TimeUnit.DAYS.toMillis(days.toLong())) return retryApp(days)
        check(manual = false)
    }

    private suspend fun checkModels(manual: Boolean, s: Settings): Status {
        val commit = get("https://api.github.com/repos/${Catalog.REPO}/commits/HEAD", "application/vnd.github.sha").trim()
        if (commit.length != 40) throw IOException("unexpected answer from GitHub")
        val tree = JSONObject(get("https://api.github.com/repos/${Catalog.REPO}/git/trees/$commit?recursive=1"))
            .getJSONArray("tree")
        val remote = HashMap<String, Pair<String, Long>>()
        for (i in 0 until tree.length()) {
            val e = tree.getJSONObject(i)
            if (e.optString("type") == "blob") remote[e.getString("path")] = e.getString("sha") to e.optLong("size")
        }
        val known = Catalog.builtInFiles
        val newest = known.mapNotNull { f ->
            val (sha, size) = remote[f.path] ?: return@mapNotNull null
            if (sha == f.sha1) null else f.copy(sha1 = sha, size = size, commit = commit)
        }
        val added = remote.mapNotNull { (path, f) -> Catalog.newPack(path, size = f.second, sha1 = f.first, commit = commit) }
        models.rememberLatest(newest, added)

        var rejected = prefs.getStringSet(REJECTED, emptySet()).orEmpty()
        val pending = models.installedFiles().mapNotNull { f ->
            val (sha, size) = remote[f.path] ?: return@mapNotNull null
            if (sha == models.installedVersion(f) || sha in rejected) null else f.copy(sha1 = sha, size = size, commit = commit)
        }
        if (pending.isEmpty()) return Status.UpToDate(0)
        if (!manual && !s.updateOnMobile && metered()) return Status.Waiting(pending.size)

        var done = 0
        for (f in pending) {
            _status.value = Status.Updating(done, pending.size)
            try {
                models.update(f)
                done++
            } catch (e: IOException) {
                // a file this app cannot load is not tried again; anything else is, next time
                if (e.message?.startsWith("incompatible") == true) {
                    rejected = rejected + f.sha1
                    prefs.edit().putStringSet(REJECTED, rejected).apply()
                } else {
                    throw e
                }
            }
        }
        return Status.UpToDate(done)
    }

    /** If only the question for a new app version failed last time, it does not wait for another interval. */
    private suspend fun retryApp(days: Int) {
        val since = System.currentTimeMillis() - prefs.getLong(LAST_APP_CHECK, 0L)
        if (since in 0 until TimeUnit.DAYS.toMillis(days.toLong())) return
        withContext(Dispatchers.IO) { runCatching { checkApp() } }
    }

    private fun checkApp() {
        if (UpdateSource.isFDroid(UpdateSource.of(context))) {
            val installed = PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))
            val answer = try {
                get(UpdateSource.fDroidApi(context))
            } catch (e: IOException) {
                // from another repository in the F-Droid app: that app has to notice new versions by itself
                if (e.message == "HTTP 404") null else throw e
            }
            return remember(answer?.let { UpdateSource.fDroidVersion(it, installed) }?.let { AppRelease(it, "") })
        }
        val o = JSONObject(get("https://api.github.com/repos/$APP_REPO/releases/latest"))
        val version = o.getString("tag_name").removePrefix("v")
        val assets: JSONArray = o.optJSONArray("assets") ?: JSONArray()
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.getString("name").endsWith(".apk") }
        val url = apk?.getString("browser_download_url") ?: o.getString("html_url")
        val current = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        remember(AppRelease(version, url).takeIf { newer(version, current) })
    }

    private fun remember(release: AppRelease?) {
        prefs.edit().putString(APP_VERSION, release?.version).putString(APP_URL, release?.url)
            .putLong(LAST_APP_CHECK, System.currentTimeMillis()).apply()
        _appRelease.value = release
    }

    private fun readRelease(): AppRelease? {
        val v = prefs.getString(APP_VERSION, null) ?: return null
        val url = prefs.getString(APP_URL, null) ?: return null
        val current = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
        return AppRelease(v, url).takeIf { newer(v, current) }
    }

    private fun metered(): Boolean =
        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true

    private fun get(url: String, accept: String = "application/vnd.github+json"): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "VollaSpeech")
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val JOB_ID = 1001
        private const val APP_REPO = "AlphaMiro9/Volla-Speech"
        private const val LAST_CHECK = "last_check"
        private const val LAST_APP_CHECK = "last_app_check"
        private const val REJECTED = "rejected"
        private const val APP_VERSION = "app_version"
        private const val APP_URL = "app_url"

        /** "0.10.0" is newer than "0.9.2", and "0.5.0" newer than its pre-releases "0.5.0-beta2" and "0.5.0-beta1". */
        internal fun newer(candidate: String, current: String): Boolean {
            val byNumber = compareParts(numbers(candidate), numbers(current))
            if (byNumber != 0) return byNumber > 0
            val a = candidate.substringAfter('-', "")
            val b = current.substringAfter('-', "")
            if (a.isEmpty() || b.isEmpty()) return a.isEmpty() && b.isNotEmpty()
            val byName = a.trimEnd(Char::isDigit).compareTo(b.trimEnd(Char::isDigit)) // alpha < beta < rc
            return if (byName != 0) byName > 0 else suffixNumber(a) > suffixNumber(b)
        }

        private fun numbers(version: String) = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

        private fun suffixNumber(suffix: String) = suffix.takeLastWhile(Char::isDigit).toIntOrNull() ?: 0

        private fun compareParts(a: List<Int>, b: List<Int>): Int =
            (0 until maxOf(a.size, b.size)).map { a.getOrElse(it) { 0 }.compareTo(b.getOrElse(it) { 0 }) }
                .firstOrNull { it != 0 } ?: 0

        /** (Re)plans the periodic check from the settings; interval 0 cancels it. */
        fun schedule(context: Context, s: Settings) {
            val jobs = context.getSystemService(JobScheduler::class.java) ?: return
            if (s.updateIntervalDays <= 0) {
                jobs.cancel(JOB_ID)
                return
            }
            val period = TimeUnit.DAYS.toMillis(s.updateIntervalDays.toLong())
            val network = if (s.updateOnMobile) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_UNMETERED
            // rescheduling restarts the period: only when something changed
            val existing = jobs.getPendingJob(JOB_ID)
            @Suppress("DEPRECATION")
            if (existing != null && existing.intervalMillis == period && existing.networkType == network) return
            jobs.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(context, UpdateJobService::class.java))
                    .setPeriodic(period)
                    .setRequiredNetworkType(network)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
        }
    }
}

/** The scheduled update check. */
class UpdateJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val app = vollaApp
        app.appScope.launch {
            app.updater.check(manual = false)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
