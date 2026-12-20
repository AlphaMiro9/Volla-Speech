package app.vollaspeech.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class DecimatorTest {

    /** How loud (as an amplitude) a [hz] tone of 10000 is after a few chunks of it. */
    private fun loudness(hz: Int): Double {
        val d = Decimator()
        val to = ShortArray(640)
        repeat(4) { c ->
            d.run(ShortArray(1920) { i -> (10_000 * sin(2 * PI * hz * (c * 1920 + i) / 48_000)).toInt().toShort() }, to)
        }
        return sqrt(2 * to.sumOf { it.toDouble() * it } / to.size)
    }

    @Test
    fun speechPasses() {
        for (hz in listOf(200, 1_000, 4_000, 6_000)) assertEquals("$hz Hz", 10_000.0, loudness(hz), 500.0)
    }

    @Test
    fun whatWouldFoldBackIsGone() {
        for (hz in listOf(10_000, 15_000, 20_000)) assertTrue("$hz Hz: ${loudness(hz)}", loudness(hz) < 100)
    }

    @Test
    fun chunksJoinWithoutAStep() {
        val tone = ShortArray(3840) { (10_000 * sin(2 * PI * 440 * it / 48_000)).toInt().toShort() }
        val whole = ShortArray(1280).also { Decimator().run(tone, it) }
        val d = Decimator()
        val parts = List(2) { c -> ShortArray(640).also { d.run(tone.copyOfRange(c * 1920, (c + 1) * 1920), it) } }
        assertEquals(whole.toList(), parts.flatMap { it.toList() })
    }
}
