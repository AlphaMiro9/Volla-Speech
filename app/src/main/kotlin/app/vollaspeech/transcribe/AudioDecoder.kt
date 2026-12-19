package app.vollaspeech.transcribe

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The file has no sound, or none this phone can decode. */
class NoAudioException(cause: Throwable? = null) : IOException("no audio", cause)

/** The sound of an audio or video file, decoded with the phone's own codecs. */
internal class AudioDecoder(private val context: Context, uri: Uri) : AutoCloseable {
    private val extractor = MediaExtractor()
    /** A copy of the file, if its app only hands it out as a stream. */
    private var copy: File? = null
    private val track: Int
    private val format: MediaFormat

    /** There are pictures too. */
    val isVideo: Boolean
    /** 0 if unknown. */
    val durationMs: Long

    init {
        try {
            open(uri)
            val formats = List(extractor.trackCount, extractor::getTrackFormat)
            fun MediaFormat.isA(kind: String) = getString(MediaFormat.KEY_MIME).orEmpty().startsWith(kind)
            track = formats.indexOfFirst { it.isA("audio/") }
            if (track < 0) throw NoAudioException()
            format = formats[track]
            isVideo = formats.any { it.isA("video/") }
            durationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else 0
            extractor.selectTrack(track)
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    private fun open(uri: Uri) {
        try {
            extractor.setDataSource(context, uri, null)
        } catch (_: IOException) {
            val file = File.createTempFile("recording", null, context.cacheDir).also { copy = it }
            val source = context.contentResolver.openInputStream(uri) ?: throw NoAudioException()
            source.use { from -> file.outputStream().use { from.copyTo(it) } }
            try {
                extractor.setDataSource(file.path)
            } catch (e: IOException) {
                throw NoAudioException(e)
            }
        }
    }

    /** Decodes everything; [onPcm] gets interleaved 16-bit samples, their count, rate and number of channels. */
    fun decode(onPcm: (ShortArray, Int, Int, Int) -> Unit) {
        val codec = try {
            MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        } catch (e: IOException) {
            throw NoAudioException(e)
        } catch (e: IllegalArgumentException) {
            throw NoAudioException(e)
        }
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            run(codec, onPcm)
        } catch (e: MediaCodec.CodecException) {
            throw NoAudioException(e)
        } finally {
            codec.release()
        }
    }

    private fun run(codec: MediaCodec, onPcm: (ShortArray, Int, Int, Int) -> Unit) {
        val info = MediaCodec.BufferInfo()
        var out = codec.outputFormat
        var pcm = ShortArray(0)
        var fed = false
        var heardUs = 0L
        while (true) {
            if (!fed) {
                val i = codec.dequeueInputBuffer(0)
                if (i >= 0) {
                    val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                    fed = n < 0
                    if (fed) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    } else {
                        codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(info, WAIT_US)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) out = codec.outputFormat
            if (o < 0) continue
            if (info.size > 0) {
                val rate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                // sound that starts later than the pictures, or stops in between: the subtitles must stay in step
                if (isVideo) {
                    var gap = (info.presentationTimeUs - heardUs).takeIf { it > GAP_US } ?: 0
                    while (gap > 0) {
                        val us = minOf(gap, 1_000_000L)
                        val frames = (us * rate / 1_000_000).toInt()
                        onPcm(ShortArray(frames * channels), frames * channels, rate, channels)
                        heardUs += us
                        gap -= us
                    }
                }
                val data = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                data.position(info.offset).limit(info.offset + info.size)
                val float = out.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                    out.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                val n = info.size / if (float) 4 else 2
                if (pcm.size < n) pcm = ShortArray(n)
                copy(data, float, pcm, n)
                onPcm(pcm, n, rate, channels)
                heardUs += n.toLong() / channels * 1_000_000 / rate
            }
            codec.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    private fun copy(data: ByteBuffer, float: Boolean, to: ShortArray, n: Int) {
        if (float) {
            val f = data.asFloatBuffer()
            for (i in 0 until n) to[i] = (f.get(i) * 32767f).coerceIn(-32768f, 32767f).toInt().toShort()
        } else {
            data.asShortBuffer().get(to, 0, n)
        }
    }

    override fun close() {
        extractor.release()
        copy?.delete()
    }

    private companion object {
        const val WAIT_US = 10_000L
        const val GAP_US = 100_000L
    }
}
