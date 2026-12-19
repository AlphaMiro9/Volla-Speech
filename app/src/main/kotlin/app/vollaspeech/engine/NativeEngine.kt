package app.vollaspeech.engine

/**
 * The Rust core (`rust/volla-core`, `jni_api.rs`). Configs go in and snapshots come out as JSON; sessions are
 * opaque handles owned by [Recognizer], released exactly once by [nativeFinish] or [nativeCancel].
 */
internal object NativeEngine {
    init {
        System.loadLibrary("volla_core")
        nativeInit()
    }

    @JvmStatic private external fun nativeInit()

    /** Verifies [gz] against its pinned git blob id and size, then decompresses it to [out]. "" on success. */
    @JvmStatic external fun nativeInstall(gz: String, out: String, sha1: String, size: Long): String

    /** Language codes of a recognizer file, as a JSON array. */
    @JvmStatic external fun nativeModelLangs(asr: String, vad: String): String

    /** Loads what a session with this config starts with. Blocking. */
    @JvmStatic external fun nativePreload(config: String)

    /** Frees all loaded models. */
    @JvmStatic external fun nativeTrim()

    /** Starts a session at once (the model loads in the background); returns its handle. */
    @JvmStatic external fun nativeStart(config: String): Long

    /** Queues [len] samples of 16 kHz mono PCM; returns their level, 0..1. */
    @JvmStatic external fun nativePush(handle: Long, pcm: ShortArray, len: Int): Float

    /** The snapshot as JSON if it changed since the last poll, else "". */
    @JvmStatic external fun nativePoll(handle: Long): String

    /** Ends and releases the session; the final snapshot as JSON. Blocking. */
    @JvmStatic external fun nativeFinish(handle: Long): String

    /** Releases the session without waiting for it. */
    @JvmStatic external fun nativeCancel(handle: Long)

    /** Starts recognizing a recording; returns its handle, for one thread only and released by [nativeFileRelease]. */
    @JvmStatic external fun nativeFileStart(config: String): Long

    /** Queues [len] interleaved samples of any format. Blocks while the recognizer is far behind. */
    @JvmStatic external fun nativeFilePush(handle: Long, pcm: ShortArray, len: Int, rate: Int, channels: Int)

    /** No more audio follows. */
    @JvmStatic external fun nativeFileEnd(handle: Long)

    /** The next piece of text as JSON, or "" if none is ready within [waitMs]. */
    @JvmStatic external fun nativeFileNext(handle: Long, waitMs: Int): String

    /** Stops and releases the recording's session without waiting. */
    @JvmStatic external fun nativeFileRelease(handle: Long)
}
