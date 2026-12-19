package app.vollaspeech.transcribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingTextTest {

    private val json = """{"text":"Hallo.","cues":[{"start":1.5,"end":2.75,"text":"Hallo."}],"lang":"de","position":3.0,"done":false,"error":null}"""

    @Test
    fun piecesAddUp() {
        val p = Piece.parse(json)
        assertNull(p.error)
        assertEquals(3000, p.position)
        val end = Piece("", emptyList(), "", 0, done = true, error = null)
        val t = RecordingText() + p + p.copy(text = " Da.", cues = listOf(Cue(3_723_004, 3_724_000, "Da."))) + end
        assertEquals("Hallo. Da.", t.text)
        assertEquals("de", t.lang)
        assertEquals(
            "1\n00:00:01,500 --> 00:00:02,750\nHallo.\n\n2\n01:02:03,004 --> 01:02:04,000\nDa.\n\n",
            t.toSrt(),
        )
    }

    @Test
    fun theLastPieceIsEmpty() {
        val p = Piece.parse("""{"text":"","cues":[],"lang":"","position":0.0,"done":true,"error":"no pack"}""")
        assertTrue(p.done)
        assertEquals("no pack", p.error)
    }
}
