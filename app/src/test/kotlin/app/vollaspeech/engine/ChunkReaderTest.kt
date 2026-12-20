package app.vollaspeech.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkReaderTest {

    private val chunk = ShortArray(640)
    private var slept = 0L

    /** A source that has [ready] samples at each read, one after the other, then nothing more. */
    private fun reader(vararg ready: Int, patienceMs: Long? = 1_500): ChunkReader {
        val left = ArrayDeque(ready.toList())
        var next = 0
        return ChunkReader(chunk, 16, patienceMs, read = { to, from, n ->
            val got = minOf(left.removeFirstOrNull() ?: 0, n)
            for (i in 0 until got) to[from + i] = next++.toShort()
            got
        }, sleep = { slept += it })
    }

    @Test
    fun putsPiecesTogetherInOrder() {
        assertTrue(reader(0, 100, 0, 500, 40).next { true })
        assertEquals((0 until 640).toList(), chunk.map { it.toInt() })
    }

    @Test
    fun givesUpOnASourceWithoutSound() {
        assertThrows(NoSoundException::class.java) { reader().next { true } }
        assertEquals(1_520L, slept) // whole pauses of 40 ms
    }

    @Test
    fun soundStartsThePatienceAnew() {
        val pauses = IntArray(30) // 1.2 s of nothing
        assertTrue(reader(*pauses, 300, *pauses, 340).next { true })
    }

    @Test
    fun stopsWhileNothingArrives() = assertFalse(reader(patienceMs = null).next { slept < 60_000 })

    @Test
    fun reportsErrors() {
        assertThrows(IllegalStateException::class.java) { ChunkReader(chunk, 16, null, read = { _, _, _ -> -3 }).next { true } }
    }
}
