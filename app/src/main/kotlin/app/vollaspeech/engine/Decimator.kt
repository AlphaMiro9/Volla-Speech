package app.vollaspeech.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** 48 kHz to 16 kHz: a low-pass (windowed sinc) at every third sample. Keeps its history from chunk to chunk. */
internal class Decimator {

    private val history = FloatArray(TAPS - 1)

    /** Filters [from], whose size is three times that of [to], into [to]. */
    fun run(from: ShortArray, to: ShortArray) {
        val x = FloatArray(history.size + from.size)
        history.copyInto(x)
        for (i in from.indices) x[history.size + i] = from[i].toFloat()
        for (i in to.indices) {
            var sum = 0f
            for (k in 0 until TAPS) sum += x[i * FACTOR + k] * taps[k]
            to[i] = sum.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        x.copyInto(history, 0, x.size - history.size)
    }

    companion object {
        const val FACTOR = 3
        private const val TAPS = 63
        private const val CUTOFF = 7_200.0 / 48_000.0

        private val taps: FloatArray = run {
            val h = DoubleArray(TAPS) { k ->
                val t = k - (TAPS - 1) / 2
                val sinc = if (t == 0) 2 * CUTOFF else sin(2 * PI * CUTOFF * t) / (PI * t)
                sinc * (0.54 - 0.46 * cos(2 * PI * k / (TAPS - 1)))
            }
            val sum = h.sum()
            FloatArray(TAPS) { (h[it] / sum).toFloat() }
        }
    }
}
