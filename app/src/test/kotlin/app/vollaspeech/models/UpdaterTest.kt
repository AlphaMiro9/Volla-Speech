package app.vollaspeech.models

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    /** Every version is newer than all before it, and none is newer than itself or a later one. */
    @Test
    fun ordersVersions() {
        val versions = listOf(
            "0.4.0", "0.5.0-alpha1", "0.5.0-beta", "0.5.0-beta1", "0.5.0-beta2", "0.5.0-beta10", "0.5.0-rc1", "0.5.0",
            "0.5.1-beta1", "0.5.1", "0.10.0", "1.0.0",
        )
        for ((i, a) in versions.withIndex()) {
            for ((j, b) in versions.withIndex()) {
                if (i > j) assertTrue("$a > $b", Updater.newer(a, b)) else assertFalse("$a <= $b", Updater.newer(a, b))
            }
        }
    }

    @Test
    fun missingPartsCountAsZero() {
        assertFalse(Updater.newer("1.0", "1.0.0"))
        assertFalse(Updater.newer("1.0.0", "1.0"))
        assertTrue(Updater.newer("1.0.1", "1.0"))
    }
}
