package app.vollaspeech.update

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.net.toUri
import org.json.JSONObject

/** Where this copy of the app came from, and so where its updates come from. */
sealed interface UpdateSource {
    /** An app store, still on the phone: it installs the update, this app only leads there. */
    data class Store(val name: String, val packageName: String) : UpdateSource

    /** Anything else: the APK of the GitHub release, see [AppUpdater]. */
    data object GitHub : UpdateSource

    companion object {
        private val FDROID = setOf("org.fdroid.fdroid", "org.fdroid.basic")
        private const val ZAPSTORE = "dev.zapstore.app"

        fun of(context: Context): UpdateSource {
            val store = storeFor(runCatching { installer(context) }.getOrNull()) ?: return GitHub
            // removed since: nothing to lead to
            return if (context.packageManager.resolveActivity(page(context, store), 0) != null) store else GitHub
        }

        internal fun storeFor(installer: String?): Store? = when (installer) {
            in FDROID -> Store("F-Droid", installer!!)
            ZAPSTORE -> Store("Zapstore", installer)
            else -> null
        }

        private fun installer(context: Context): String? {
            val packages = context.packageManager
            return if (Build.VERSION.SDK_INT >= 30) {
                packages.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                packages.getInstallerPackageName(context.packageName)
            }
        }

        /** This app's page in [store]. */
        fun page(context: Context, store: Store): Intent =
            Intent(Intent.ACTION_VIEW, "market://details?id=${context.packageName}".toUri()).setPackage(store.packageName)

        fun isFDroid(source: UpdateSource): Boolean = source is Store && source.packageName in FDROID

        /** F-Droid builds releases itself, days after GitHub has them: what it offers is asked there. */
        fun fDroidApi(context: Context) = "https://f-droid.org/api/v1/packages/${context.packageName}"

        /** The version F-Droid suggests, if it is newer than [installed]. */
        internal fun fDroidVersion(answer: String, installed: Long): String? {
            val o = JSONObject(answer)
            val suggested = o.getLong("suggestedVersionCode")
            if (suggested <= installed) return null
            val versions = o.getJSONArray("packages")
            return (0 until versions.length()).map { versions.getJSONObject(it) }
                .firstOrNull { it.getLong("versionCode") == suggested }?.getString("versionName")
        }
    }
}
