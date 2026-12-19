package app.vollaspeech.models

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Every downloadable file: the ones this version ships with, pinned to one tinyasr commit, and the language packs
 * tinyasr has published since, which an update check adds ([discover]). Each is verified by its git blob id (SHA-1 of
 * `"blob <size>\0" + bytes`), so a download is accepted only if it is byte-for-byte the file in that commit.
 */
object Catalog {
    const val COMMIT = "27a9038d667b49350b529dfcadb45c210f98be75"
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

    /** Shared by all packs: voice activity detection, paragraph formatting and language identification. */
    val vad = RemoteFile("models/silero_vad.onnx.gz", 1_936_861, "a7c248644718ed29544de783889463a292995045", "silero_vad.onnx")
    val para = RemoteFile("models/tinypar.tpar.gz", 714_848, "32979b5bb15f2d83da7d5de3a78cd2c402d41011", "tinypar.tpar")
    val lidModel = RemoteFile("models/tinylid.bin.gz", 3_878_012, "80dfd7679551ab9c2e8e4319e77810aeadea3dd8", "tinylid.bin")

    val core: List<RemoteFile> = listOf(vad, para, lidModel)

    /** Installed by versions up to 0.8.0, which ran tinylid as WebAssembly; now it is part of the Rust core. */
    val obsolete: List<String> = listOf("tinylid.wasm")

    private val builtIn: List<Pack> = listOf(
        model("fr-de", 32_274_593, "12ade73014b8d33d2b7b12fa23b8e8fd5e9180e0", "de", "fr"),
        model("en-es-it-pt", 32_201_841, "fa7fd4dd5521159511303a93b307cef17dfbd7b7", "en", "es", "it", "pt"),
        model("en-ru-uk", 33_400_935, "b3c9fc7d8f0270eaeae847dfb85d43e81450308f", "en", "ru", "uk"),
        model("pl-cs-sk", 31_813_790, "793fdfaa21522e330f0e2d62b8bd8154be4d40df", "pl", "cs", "sk"),
        model("bg-sr-hr-bs-sl-mk", 36_792_926, "b9ac452fb4267758da0232cb4420d6fa2fa7e804", "bg", "sr", "hr", "bs", "sl", "mk"),
        model("tr-az", 31_313_514, "1aaa2c366bd33dc6d269f126d5704a2b4aecc2c7", "tr", "az"),
        model("ar", 31_288_207, "e5b5af55e1ffcb6a8810ac80c3f84070c519e02d", "ar"),
        // a language of its own pack comes before the shared one: it is newer, and the one to suggest
        model("fa", 35_815_700, "548616f1c77cf1bc24e23b851b1d4f83310f2871", "fa"),
        model("en-fa", 30_111_631, "7e05ada18689b74815f301c02157c898bbd855a5", "en", "fa"),
        model("hi-mr-ur", 31_845_599, "27176a4e7ca0cb5f1b4fe709a5c60c257c372aeb", "hi", "mr", "ur"),
        model("id-ms", 31_307_751, "e62b09365ba24bfeb475a8704dd6c37104669bf6", "id", "ms"),
        model("vi", 36_794_081, "eeb9ddeb0ea627bf6e808eb1381d3c5a2d6fd790", "vi"),
        model("zh", 37_248_441, "ba43ae0609a817720c61a403bf7f7dd3039740b4", "zh"),
        model("ko", 37_771_646, "f9bdfb76ffc02fc10a2ae16b1b759f62f5679b08", "ko"),
        model("en-km", 30_127_841, "d27d2c9df9ecf6fdb60a7a4f5a08e22a402c2264", "en", "km"),
        model("uz", 34_192_850, "c401f86636f691edb358866ac1deafed68cc812f", "uz"),
        model("nl-sv-no-da-is-af", 38_278_216, "3899856af968762647f00c6d296a93497e87b93b", "nl", "sv", "no", "da", "is", "af"),
        model("hu-fi-et", 37_774_766, "06470ed242f8447ce4fbd9ff5474ab6a1bc18161", "hu", "fi", "et"),
        model("ro-sq", 36_809_390, "46092b338d97dc2892daa5025f33ea5ce5cccf6c", "ro", "sq"),
        model("el", 35_845_004, "5818dac493899ecc51719473660717419e3ff072", "el"),
        model("lt-lv", 36_807_639, "86b59bf69fd4cba0d93dbf651f8c6f20320f57d8", "lt", "lv"),
        model("he", 37_799_563, "31950e1a4d12af7f8964f91aefaf7d0b8449eb45", "he"),
        model("ka-hy", 36_813_389, "912d07579523bce90740b97f6c34507873ecd3dd", "ka", "hy"),
        model("kk-ky", 37_766_871, "2c7ee4f5d434a94861f4b47bc2fa406a59605ee1", "kk", "ky"),
        model("ja", 38_764_152, "72c82e4d2acc91d8a00adabec8f50d2e7c1266e4", "ja"),
        model("yue", 39_728_127, "072482a3ba57013df0d1028769ff7af8dfa1e42d", "yue"),
        model("th-lo", 36_804_890, "63c26a1290c918b402e7cb198f3a9e934bc73ff5", "th", "lo"),
        model("my", 35_838_550, "43675ed1906ef782fd3e6638925d9512b7a50d9a", "my"),
        model("ta-te-kn-ml", 38_749_394, "023013fca051f4992c716fc187a42eb3ffd15deb", "ta", "te", "kn", "ml"),
        model("bn", 35_834_382, "ee34ebaeaf5d2688142e9a1fb9daab21744f19a0", "bn"),
        model("gu-bn-pa-si-or-as", 38_290_793, "55dd275c1bdfaf5ed1d01f5681bac8d145a0c1f2", "gu", "bn", "pa", "si", "or", "as"),
        model("am", 36_730_123, "16a7dd25be899759c681947841406842d7687f32", "am"),
        model("be", 36_771_925, "4511fad2161cfce94c09f848f9a7ce9930f0c2af", "be"),
        model("ku", 36_787_172, "de6b8d4792a4e1aaaba0ccf8cc228ff0fa72f65a", "ku"),
        model("mn", 36_715_471, "a41a44c3da359041fa0ba9e0a9220cd4bd11a799", "mn"),
        model("tg", 36_742_404, "4890e8659d226ac50c34392eb592f522c1387aa7", "tg"),
        model("tk", 36_778_359, "4747052681da3087fc354083ac8924fad98e2e24", "tk"),
        model("tt-ba", 37_754_690, "a1416247f9cfb009222f5ae4fe6ee2463b132fdb", "tt", "ba"),
    )

    val builtInFiles: List<RemoteFile> = builtIn.map { it.file } + core

    private val _all = MutableStateFlow(builtIn)

    /** Every known pack: the built-in ones, then the ones update checks found. */
    val all: StateFlow<List<Pack>> = _all.asStateFlow()
    val packs: List<Pack> get() = _all.value

    /** Recognizers are named after the languages they know: "models/lt-lv.tzf.gz". */
    private val packPath = Regex("models/([a-z]{2,3}(?:-[a-z]{2,3})*)\\.tzf\\.gz")

    /** The pack a repository file holds, if it is a recognizer this version does not ship with. */
    fun newPack(path: String, size: Long, sha1: String, commit: String): Pack? {
        val id = packPath.matchEntire(path)?.groupValues?.get(1) ?: return null
        if (builtIn.any { it.id == id }) return null
        return Pack(id, id.split('-').map(::baseLanguage).distinct(), RemoteFile(path, size, sha1, "$id.tzf", commit))
    }

    /** Offers [found] next to the built-in packs (replaces what was found before). */
    fun discover(found: List<Pack>) {
        _all.value = builtIn + found
    }

    /** The base code the models use for a BCP 47 tag or a model code: "de-DE" -> "de", "nb-NO" -> "no". */
    fun baseLanguage(tag: String): String {
        val base = tag.replace('_', '-').substringBefore('-').lowercase()
        return ALIASES[base] ?: base
    }

    /** Other codes phones use for the same language. */
    private val ALIASES = mapOf("iw" to "he", "in" to "id", "nb" to "no", "nn" to "no", "cmn" to "zh", "ckb" to "ku", "kmr" to "ku")

    fun pack(id: String): Pack? = packs.firstOrNull { it.id == id }

    /** The pack whose recognizer is at [path] in the repository. */
    fun packAt(path: String): Pack? = packs.firstOrNull { it.file.path == path }

    /** The pack to suggest first for a device language (base code). */
    fun suggestedFor(lang: String): Pack? = baseLanguage(lang).let { l -> packs.firstOrNull { l in it.languages } }

    /** What a new phone in [lang] is offered: its own language, or English where there is no model for it. */
    fun firstOffer(lang: String): Pack = suggestedFor(lang) ?: checkNotNull(suggestedFor("en"))
}
