package app.vollaspeech.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DictionaryTest {
    private fun corrected(before: String, after: String) = Dictionary.corrected(before, after)

    @Test
    fun aWordPutRight() {
        assertEquals("dummy", corrected("This is the Danny output.", "This is the dummy output."))
        assertEquals("Grindelwald", corrected("Am Samstag in Grindel wald?", "Am Samstag in Grindelwald?"))
        assertEquals("Zapstore", corrected("Es ist im Sab Store.", "Es ist im Zapstore."))
        // the space dictation adds after the last word makes no difference
        assertEquals("Aebischer", corrected("Frau Ebischer", "Frau Aebischer "))
    }

    @Test
    fun otherChangesAreNoCorrection() {
        assertNull(corrected("Bis morgen", "Bis morgen"))
        assertNull(corrected("Bis morgen", "Bis morgen dann"))
        assertNull(corrected("Bis morgen dann", "Bis morgen"))
        assertNull(corrected("das haus ist alt.", "das Haus ist alt."))
        assertNull(corrected("Bis morgen.", "Bis morgen!"))
        assertNull(corrected("Wir kommen am Montag", "Wir kommen am Freitagabend"))
        assertNull(corrected("um 10 Uhr", "um 11 Uhr"))
        assertNull(corrected("", "Hallo"))
    }

    @Test
    fun wordsAreKeptOnceNewestFirst() {
        assertEquals(listOf("Rust", "Kotlin"), Dictionary.add(listOf("Kotlin"), "  Rust "))
        assertEquals(listOf("Kotlin", "Rust"), Dictionary.add(listOf("Rust", "kotlin"), "Kotlin"))
        assertEquals(listOf("Frau Aebischer"), Dictionary.add(emptyList(), "Frau \n Aebischer"))
        assertEquals(emptyList<String>(), Dictionary.add(emptyList(), " 12 "))
    }

    @Test
    fun aFullListTakesNoMore() {
        val full = List(Dictionary.MAX_WORDS) { "word$it" }
        assertEquals(full, Dictionary.add(full, "Rust"))
        assertEquals("WORD3", Dictionary.add(full, "WORD3").first())
    }
}
