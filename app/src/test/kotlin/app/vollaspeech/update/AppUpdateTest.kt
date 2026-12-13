package app.vollaspeech.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class AppUpdateTest {
    @Test
    fun storesLeadBackToThemselves() {
        assertEquals("F-Droid", UpdateSource.storeFor("org.fdroid.fdroid")?.name)
        assertEquals("org.fdroid.basic", UpdateSource.storeFor("org.fdroid.basic")?.packageName)
        assertEquals("Zapstore", UpdateSource.storeFor("dev.zapstore.app")?.name)
    }

    @Test
    fun anythingElseIsGitHub() {
        assertNull(UpdateSource.storeFor(null))
        assertNull(UpdateSource.storeFor("com.android.packageinstaller"))
        assertNull(UpdateSource.storeFor("app.vollaspeech")) // updated itself before
    }

    @Test
    fun fDroidOffersOnlyWhatIsNewer() {
        val answer = """{"suggestedVersionCode":6,"packages":[
            {"versionName":"0.6.0-beta1","versionCode":7},{"versionName":"0.5.0","versionCode":6}]}"""
        assertEquals("0.5.0", UpdateSource.fDroidVersion(answer, installed = 4))
        assertNull(UpdateSource.fDroidVersion(answer, installed = 6))
        assertNull(UpdateSource.fDroidVersion(answer, installed = 7))
    }

    @Test
    fun findsTheApkAndItsChecksum() {
        val release = AppUpdater.release(
            """{"assets":[
            {"name":"VollaSpeech-0.5.0.apk.sha256","size":88,"digest":"sha256:00","browser_download_url":"https://example.org/sum"},
            {"name":"VollaSpeech-0.5.0.apk","size":12,"digest":"sha256:AB","browser_download_url":"https://example.org/apk"}]}""",
        )
        assertEquals("https://example.org/apk", release.url)
        assertEquals(12L, release.size)
        assertEquals("ab", release.sha256)
    }

    @Test
    fun noUpdateWithoutChecksumOrApk() {
        assertThrows(IOException::class.java) {
            AppUpdater.release("""{"assets":[{"name":"a.apk","size":1,"digest":null,"browser_download_url":"https://example.org"}]}""")
        }
        assertThrows(IOException::class.java) { AppUpdater.release("""{"assets":[]}""") }
    }
}
