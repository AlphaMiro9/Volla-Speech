package app.vollaspeech.captions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionLinesTest {

    @Test
    fun everySentenceStartsALine() {
        assertEquals(CaptionLines("", "Hallo"), CaptionLines.of("Hallo"))
        assertEquals(CaptionLines("Hallo.", "Wie geht es"), CaptionLines.of("Hallo. Wie geht es"))
        assertEquals(CaptionLines("Wie geht es dir?", "Gut."), CaptionLines.of("Hallo. Wie geht es dir? Gut."))
        assertEquals(CaptionLines(), CaptionLines.of(""))
    }

    @Test
    fun wordsStayInTheirLineWhileMoreAreSpoken() {
        val words = List(60) { "Wort$it" }
        var last = CaptionLines()
        for (n in 1..words.size) {
            val now = CaptionLines.of(words.take(n).joinToString(" "))
            assertTrue(now.current.length <= 80)
            assertTrue(now.current.startsWith(last.current) || now.previous == last.current)
            last = now
        }
    }

    @Test
    fun scriptsWithoutSpacesBreakToo() {
        val lines = CaptionLines.of("今天天气很好。" + "我".repeat(50))
        assertEquals("我".repeat(40), lines.previous)
        assertEquals("我".repeat(10), lines.current)
    }
}
