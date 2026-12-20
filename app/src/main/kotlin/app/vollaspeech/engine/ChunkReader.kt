package app.vollaspeech.engine

/** The source is open but delivers nothing, not even silence: something is wrong with the phone's audio. */
internal class NoSoundException : IllegalStateException("no sound")

/**
 * Cuts what [read] has ready into full chunks. It never blocks in [read]: a source that stopped delivering would keep
 * the thread, and with it the microphone, for good.
 *
 * [read] fills a buffer from an offset with at most a number of samples and returns how many there were, 0 if none are
 * ready, or an error below 0. With [patienceMs], waiting that long without a single sample is a [NoSoundException].
 */
internal class ChunkReader(
    private val chunk: ShortArray,
    private val samplesPerMs: Int,
    private val patienceMs: Long?,
    private val read: (ShortArray, Int, Int) -> Int,
    private val sleep: (Long) -> Unit = Thread::sleep,
) {

    /** Waits for the next full chunk; false if [running] ended first. */
    fun next(running: () -> Boolean): Boolean {
        var filled = 0
        var waited = 0L // counted, not measured: time the system froze the app does not count
        while (running()) {
            val n = read(chunk, filled, chunk.size - filled)
            if (n < 0) throw IllegalStateException("AudioRecord.read: $n")
            filled += n
            if (filled == chunk.size) return true
            if (n > 0) waited = 0
            if (patienceMs != null && waited >= patienceMs) throw NoSoundException()
            val pause = ((chunk.size - filled) / samplesPerMs).toLong().coerceAtLeast(MIN_PAUSE_MS)
            sleep(pause)
            waited += pause
        }
        return false
    }

    private companion object {
        const val MIN_PAUSE_MS = 5L
    }
}
