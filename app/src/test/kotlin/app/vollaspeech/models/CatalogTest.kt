package app.vollaspeech.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogTest {
    /** The languages the app is translated into, as the resource folders name them. */
    private val appLanguages = File("src/main/res").list().orEmpty()
        .filter { it.startsWith("values-") && File("src/main/res/$it/strings.xml").exists() }
        .map { it.removePrefix("values-").removePrefix("b+") } + "en"

    /** Whoever can read the app in their language is offered that language right after installing it. */
    @Test
    fun everyAppLanguageIsOfferedAtOnce() {
        for (l in appLanguages) assertTrue(l, Catalog.baseLanguage(l) in Catalog.firstOffer(l).languages)
    }

    /** Whoever can dictate in a language can also read the app in it. */
    @Test
    fun theAppSpeaksEveryLanguageItRecognizes() =
        assertEquals(emptySet<String>(), Catalog.packs.flatMap { it.languages }.toSet() - appLanguages.map(Catalog::baseLanguage).toSet())

    @Test
    fun offersTheOwnPackOfALanguageFirst() {
        for (l in listOf("am", "be", "bn", "fa", "ku", "mn", "tg", "tk")) assertEquals(l, Catalog.firstOffer(l).id)
        assertEquals("tt-ba", Catalog.firstOffer("ba").id)
        assertEquals("ku", Catalog.firstOffer("ckb").id)
        assertEquals("nl-sv-no-da-is-af", Catalog.firstOffer("nb-NO").id)
    }

    @Test
    fun offersEnglishWithoutAModel() = assertTrue("en" in Catalog.firstOffer("sw").languages)

    @Test
    fun everyFileOnce() {
        val files = Catalog.builtInFiles
        assertEquals(files.size, files.map { it.path }.toSet().size)
        assertEquals(files.size, files.map { it.sha1 }.toSet().size)
    }
}
