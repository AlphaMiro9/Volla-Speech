package app.vollaspeech.models

/**
 * Every downloadable file, pinned to one tinyasr commit and verified by its git blob id (SHA-1 of
 * `"blob <size>\0" + bytes`), so a download is accepted only if it is byte-for-byte the file in that commit.
 */
object Catalog {
    const val COMMIT = "e4faba513ab85def7327b09df39feb0edb06e3d6"
    const val REPO = "dkaraush/tinyasr"

    data class RemoteFile(
        /** Path in the repository. */
        val path: String,
        val size: Long,
        val sha1: String,
        /** Installed file name (decompressed). */
        val installedName: String,
        /** The tinyasr commit to fetch it from: the pinned one, or a newer one an update check found. */
        val commit: String = COMMIT,
    ) {
        val url: String get() = "https://raw.githubusercontent.com/$REPO/$commit/$path"
        val downloadName: String get() = path.substringAfterLast('/')
    }

    /** A recognizer for a group of languages (base codes as the model names them, e.g. "de"). */
    data class Pack(val id: String, val languages: List<String>, val file: RemoteFile)

    private fun model(id: String, size: Long, sha1: String, vararg langs: String) =
        Pack(id, langs.toList(), RemoteFile("models/$id.tzf.gz", size, sha1, "$id.tzf"))

    val packs: List<Pack> = listOf(
        model("fr-de", 32_274_593, "12ade73014b8d33d2b7b12fa23b8e8fd5e9180e0", "de", "fr"),
        model("en-es-it-pt", 32_201_841, "fa7fd4dd5521159511303a93b307cef17dfbd7b7", "en", "es", "it", "pt"),
        model("en-ru-uk", 33_400_935, "b3c9fc7d8f0270eaeae847dfb85d43e81450308f", "en", "ru", "uk"),
        model("pl-cs-sk", 31_813_790, "793fdfaa21522e330f0e2d62b8bd8154be4d40df", "pl", "cs", "sk"),
        model("bg-sr-hr-bs-sl-mk", 36_792_926, "b9ac452fb4267758da0232cb4420d6fa2fa7e804", "bg", "sr", "hr", "bs", "sl", "mk"),
        model("tr-az", 31_313_514, "1aaa2c366bd33dc6d269f126d5704a2b4aecc2c7", "tr", "az"),
        model("ar", 31_288_207, "e5b5af55e1ffcb6a8810ac80c3f84070c519e02d", "ar"),
        model("en-fa", 30_111_631, "7e05ada18689b74815f301c02157c898bbd855a5", "en", "fa"),
        model("hi-mr-ur", 31_845_599, "27176a4e7ca0cb5f1b4fe709a5c60c257c372aeb", "hi", "mr", "ur"),
        model("id-ms", 31_307_751, "e62b09365ba24bfeb475a8704dd6c37104669bf6", "id", "ms"),
        model("vi", 36_756_266, "6b22e9119b33b2601c4757b1558c8c4a972cc80f", "vi"),
        model("zh", 37_248_441, "ba43ae0609a817720c61a403bf7f7dd3039740b4", "zh"),
        model("ko", 37_738_591, "8e58129ed2bf4c5b4379739dce955c972cca1cc5", "ko"),
        model("en-km", 30_127_841, "d27d2c9df9ecf6fdb60a7a4f5a08e22a402c2264", "en", "km"),
        model("uz", 34_192_850, "c401f86636f691edb358866ac1deafed68cc812f", "uz"),
    )

    /** Shared by all packs: voice activity detection, paragraph formatting and language identification. */
    val vad = RemoteFile("models/silero_vad.onnx.gz", 1_936_861, "a7c248644718ed29544de783889463a292995045", "silero_vad.onnx")
    val para = RemoteFile("models/tinypar.tpar.gz", 714_848, "32979b5bb15f2d83da7d5de3a78cd2c402d41011", "tinypar.tpar")
    val lidModel = RemoteFile("models/tinylid.bin.gz", 3_873_157, "bd9fb15e1a00b41bc23e5e8994e2f63b3ab2c83a", "tinylid.bin")
    val lidWasm = RemoteFile("web/tinylid.wasm", 94_406, "3369c1c634eb0c7731bdc7e7343a117d0bcd553c", "tinylid.wasm")

    val core: List<RemoteFile> = listOf(vad, para, lidModel, lidWasm)

    fun pack(id: String): Pack? = packs.firstOrNull { it.id == id }

    /** The pack whose recognizer is at [path] in the repository. */
    fun packAt(path: String): Pack? = packs.firstOrNull { it.file.path == path }

    /** The pack to suggest first for a device language (base code). */
    fun suggestedFor(lang: String): Pack? = packs.firstOrNull { lang in it.languages }
}
