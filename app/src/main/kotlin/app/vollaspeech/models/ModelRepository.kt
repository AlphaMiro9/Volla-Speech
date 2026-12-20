package app.vollaspeech.models

import android.content.Context
import app.vollaspeech.engine.NativeEngine
import app.vollaspeech.settings.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/** An installed recognizer and the language codes it reports. */
data class InstalledPack(val id: String, val path: String, val languages: List<String>)

sealed interface PackState {
    data object Available : PackState
    data class Downloading(val progress: Float) : PackState
    data object Installing : PackState
    data class Installed(val pack: InstalledPack) : PackState
    data class Failed(val reason: String) : PackState
}

/**
 * Language packs on the device: download (resumable, verified, then decompressed by the Rust core), delete, and
 * the engine configuration built from what is installed. The network is touched only here, and only on request.
 */
class ModelRepository(context: Context, private val scope: CoroutineScope) {
    private val modelDir = File(context.filesDir, "models").apply { mkdirs() }
    private val downloadDir = File(context.noBackupFilesDir, "downloads").apply { mkdirs() }
    private val manifest = File(modelDir, "installed.json")
    /** Installed file name -> git blob id of the version on disk (files from before updates existed: the catalog one). */
    private val versionsFile = File(modelDir, "versions.json")
    /** Repository path -> newest version an update check found, and packs new since this app version; downloads use it. */
    private val latestFile = File(modelDir, "latest.json")
    private val versions = readJsonMap(versionsFile).toMutableMap()
    @Volatile private var latest = readLatest()
    private val coreLock = Mutex()
    private val manifestLock = Any()
    private val jobs = mutableMapOf<String, Job>()

    private val _states = MutableStateFlow<Map<String, PackState>>(emptyMap())
    val states: StateFlow<Map<String, PackState>> = _states.asStateFlow()

    private val _installed = MutableStateFlow<List<InstalledPack>>(emptyList())
    val installed: StateFlow<List<InstalledPack>> = _installed.asStateFlow()

    init {
        Catalog.obsolete.forEach { File(modelDir, it).delete() }
        discover(latest)
        val packs = readManifest().filter { File(it.path).exists() }
        _installed.value = packs
        _states.value = Catalog.packs.associate { p ->
            p.id to (packs.firstOrNull { it.id == p.id }?.let { PackState.Installed(it) } ?: PackState.Available)
        }
    }

    private fun file(f: Catalog.RemoteFile) = File(modelDir, f.installedName)

    val coreInstalled: Boolean get() = Catalog.core.all { file(it).exists() }

    // ---- downloads ---------------------------------------------------------------------------------------------

    fun download(packId: String) {
        val pack = Catalog.pack(packId)?.let { it.copy(file = resolve(it.file)) } ?: return
        synchronized(jobs) {
            if (jobs[packId]?.isActive == true) return
            jobs[packId] = scope.launch(Dispatchers.IO) {
                setState(packId, PackState.Downloading(0f))
                try {
                    val core = Catalog.core.filterNot { file(it).exists() }.map(::resolve)
                    val total = (core.sumOf { it.size } + pack.file.size).toFloat()
                    var done = 0L
                    coreLock.withLock {
                        for (f in core.filterNot { file(it).exists() }) {
                            fetch(f) { n -> setState(packId, PackState.Downloading((done + n) / total)) }
                            done += f.size
                            install(f)
                        }
                    }
                    fetch(pack.file) { n -> setState(packId, PackState.Downloading((done + n) / total)) }
                    setState(packId, PackState.Installing)
                    install(pack.file)
                    val path = file(pack.file).absolutePath
                    val langs = try {
                        JSONArray(NativeEngine.nativeModelLangs(path, file(Catalog.vad).absolutePath))
                    } catch (e: RuntimeException) {
                        // a newer model format than this app version knows
                        file(pack.file).delete()
                        throw IOException("incompatible model: ${e.message}")
                    }
                    val installedPack = InstalledPack(packId, path, List(langs.length()) { langs.getString(it) })
                    synchronized(manifestLock) {
                        _installed.update { list -> list.filterNot { it.id == packId } + installedPack }
                        writeManifest(_installed.value)
                    }
                    setState(packId, PackState.Installed(installedPack))
                } catch (e: CancellationException) {
                    setState(packId, PackState.Available)
                    throw e
                } catch (e: Exception) {
                    setState(packId, PackState.Failed(e.message ?: e.javaClass.simpleName))
                } finally {
                    synchronized(jobs) { jobs.remove(packId) }
                }
            }
        }
    }

    fun cancel(packId: String) {
        synchronized(jobs) { jobs[packId]?.cancel() }
    }

    suspend fun delete(packId: String) = withContext(Dispatchers.IO) {
        // a download that is just being installed would bring the file back
        synchronized(jobs) { jobs[packId] }?.cancelAndJoin()
        val pack = Catalog.pack(packId) ?: return@withContext
        NativeEngine.nativeTrim()
        file(pack.file).delete()
        synchronized(versions) { versions.remove(pack.file.installedName) }
        File(downloadDir, pack.file.downloadName + ".part").delete()
        synchronized(manifestLock) {
            _installed.update { list -> list.filterNot { it.id == packId } }
            writeManifest(_installed.value)
        }
        setState(packId, PackState.Available)
    }

    private fun setState(id: String, s: PackState) = _states.update { it + (id to s) }

    /** Downloads [f] into the download folder, resuming a partial file. */
    private suspend fun fetch(f: Catalog.RemoteFile, onProgress: (Long) -> Unit) {
        val part = File(downloadDir, f.downloadName + ".part")
        val done = File(downloadDir, f.downloadName)
        if (done.exists() && done.length() == f.size) return
        var attempt = 0
        while (true) {
            try {
                fetchOnce(f, part, onProgress)
                break
            } catch (e: IOException) {
                coroutineContext.ensureActive()
                if (++attempt >= 3) throw e
                kotlinx.coroutines.delay(1_000L * attempt)
            }
        }
        if (!part.renameTo(done)) throw IOException("rename failed")
    }

    private suspend fun fetchOnce(f: Catalog.RemoteFile, part: File, onProgress: (Long) -> Unit) {
        var have = if (part.exists()) part.length() else 0L
        if (have > f.size) {
            part.delete()
            have = 0
        }
        if (have == f.size) return
        val conn = (URL(f.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("Accept-Encoding", "identity")
            if (have > 0) setRequestProperty("Range", "bytes=$have-")
        }
        try {
            val code = conn.responseCode
            val append = code == HttpURLConnection.HTTP_PARTIAL
            if (code != HttpURLConnection.HTTP_OK && !append) throw IOException("HTTP $code")
            if (!append) have = 0
            conn.inputStream.use { input ->
                FileOutputStream(part, append).use { out ->
                    val buf = ByteArray(256 * 1024)
                    var lastReport = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        have += n
                        if (have - lastReport > 512 * 1024) {
                            lastReport = have
                            onProgress(have)
                        }
                    }
                    out.fd.sync()
                }
            }
            onProgress(have)
            if (have != f.size) throw IOException("incomplete download ($have of ${f.size} bytes)")
        } finally {
            conn.disconnect()
        }
    }

    /** Verifies the downloaded file against the catalog and installs it (Rust: hash, gunzip, atomic rename). */
    private fun install(f: Catalog.RemoteFile) {
        val dl = File(downloadDir, f.downloadName)
        val err = NativeEngine.nativeInstall(dl.absolutePath, file(f).absolutePath, f.sha1, f.size)
        dl.delete()
        if (err.isNotEmpty()) throw IOException(err)
        recordVersion(f)
    }

    // ---- updates -----------------------------------------------------------------------------------------------

    /** The newest known version of [f]. */
    private fun resolve(f: Catalog.RemoteFile): Catalog.RemoteFile = latest[f.path] ?: f

    /** Every catalog file that is on the device: shared files and installed recognizers. */
    fun installedFiles(): List<Catalog.RemoteFile> =
        Catalog.core.filter { file(it).exists() } +
            _installed.value.mapNotNull { p -> Catalog.pack(p.id)?.file }

    /** The git blob id of the version of [f] on the device. */
    fun installedVersion(f: Catalog.RemoteFile): String = synchronized(versions) { versions[f.installedName] } ?: f.sha1

    /**
     * Remembers what an update check found, so that later downloads fetch the newest files: newer versions of the
     * built-in [files], and [added] packs, which show up in the list of languages from now on.
     */
    fun rememberLatest(files: List<Catalog.RemoteFile>, added: List<Catalog.Pack>) {
        // a pack that is gone from the repository stays while it is in use
        val kept = Catalog.packs.filter { p ->
            p.file.path in latest && Catalog.builtInFiles.none { it.path == p.file.path } &&
                added.none { it.id == p.id } && _states.value[p.id].let { it != null && it !is PackState.Available }
        }
        val next = (files + (added + kept).map { it.file }).associateBy { it.path }
        latest = next
        val o = JSONObject()
        next.values.forEach { o.put(it.path, JSONObject().put("sha", it.sha1).put("size", it.size).put("commit", it.commit)) }
        writeAtomically(latestFile, o.toString())
        discover(next)
        _states.update { old -> Catalog.packs.associate { it.id to (old[it.id] ?: PackState.Available) } }
    }

    private fun discover(files: Map<String, Catalog.RemoteFile>) =
        Catalog.discover(files.values.mapNotNull { Catalog.newPack(it.path, it.size, it.sha1, it.commit) }.sortedBy { it.id })

    /**
     * Replaces an installed file with [f] (a newer version): downloads and verifies it next to the old one, makes
     * sure this app can load it, and only then swaps it in. On any failure the old file stays.
     */
    suspend fun update(f: Catalog.RemoteFile) = withContext(Dispatchers.IO) {
        fetch(f) {}
        val dl = File(downloadDir, f.downloadName)
        val fresh = File(modelDir, f.installedName + ".new")
        val err = NativeEngine.nativeInstall(dl.absolutePath, fresh.absolutePath, f.sha1, f.size)
        dl.delete()
        if (err.isNotEmpty()) throw IOException(err)
        val pack = Catalog.packAt(f.path)
        val langs = try {
            pack?.let { JSONArray(NativeEngine.nativeModelLangs(fresh.absolutePath, file(Catalog.vad).absolutePath)) }
        } catch (e: RuntimeException) {
            fresh.delete()
            throw IOException("incompatible model: ${e.message}")
        } finally {
            NativeEngine.nativeTrim()
        }
        if (!fresh.renameTo(file(f))) throw IOException("rename failed")
        recordVersion(f)
        if (pack != null && langs != null) {
            val updated = InstalledPack(pack.id, file(f).absolutePath, List(langs.length()) { langs.getString(it) })
            synchronized(manifestLock) {
                _installed.update { list -> list.map { if (it.id == pack.id) updated else it } }
                writeManifest(_installed.value)
            }
            setState(pack.id, PackState.Installed(updated))
        }
    }

    private fun recordVersion(f: Catalog.RemoteFile) {
        synchronized(versions) {
            versions[f.installedName] = f.sha1
            writeAtomically(versionsFile, JSONObject(versions as Map<*, *>).toString())
        }
    }

    private fun readJsonMap(f: File): Map<String, String> = runCatching {
        val o = JSONObject(f.readText())
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    private fun readLatest(): Map<String, Catalog.RemoteFile> = runCatching {
        val o = JSONObject(latestFile.readText())
        o.keys().asSequence().mapNotNull { path ->
            val v = o.getJSONObject(path)
            val (sha, size, commit) = Triple(v.getString("sha"), v.getLong("size"), v.getString("commit"))
            val file = Catalog.builtInFiles.firstOrNull { it.path == path }?.copy(sha1 = sha, size = size, commit = commit)
                ?: Catalog.newPack(path, size, sha, commit)?.file
                ?: return@mapNotNull null
            path to file
        }.toMap()
    }.getOrDefault(emptyMap())

    private fun writeAtomically(target: File, text: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(target)
    }

    // ---- manifest ----------------------------------------------------------------------------------------------

    private fun readManifest(): List<InstalledPack> = runCatching {
        val o = JSONObject(manifest.readText())
        o.keys().asSequence().mapNotNull { id ->
            val pack = Catalog.pack(id) ?: return@mapNotNull null
            val a = o.getJSONArray(id)
            InstalledPack(id, file(pack.file).absolutePath, List(a.length()) { a.getString(it) })
        }.toList()
    }.getOrDefault(emptyList())

    private fun writeManifest(packs: List<InstalledPack>) {
        val o = JSONObject()
        packs.forEach { o.put(it.id, JSONArray(it.languages)) }
        val tmp = File(modelDir, "installed.json.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(manifest)
    }

    // ---- engine configuration ----------------------------------------------------------------------------------

    /** [requested] (a BCP 47 tag from EXTRA_LANGUAGE) when no installed pack recognizes it; null if it is fine. */
    fun missingLanguage(requested: String?): String? =
        requested?.takeIf { it.isNotBlank() && matchLanguage(it, installedLanguages()) == null }

    /** Every installed language code, in pack order, without duplicates (English is in several packs). */
    fun installedLanguages(): List<String> = _installed.value.flatMap { it.languages }.distinct()

    /** The JSON config for a session (see `engine.rs` `Config`); null when nothing is installed. */
    fun engineConfig(settings: Settings, requestedLanguage: String? = null): String? {
        val packs = _installed.value
        if (packs.isEmpty() || !file(Catalog.vad).exists()) return null
        val installedLangs = installedLanguages()
        val requested = requestedLanguage?.let { matchLanguage(it, installedLangs) }
        // an app asked for a language that is not here: never fall back to another one silently
        if (requestedLanguage != null && requested == null) return null
        val candidates = when {
            requested != null -> listOf(requested)
            settings.autoDetect -> settings.autoLanguages.filter { it in installedLangs }
            else -> listOfNotNull(matchLanguage(settings.fixedLanguage, installedLangs))
        }
        return JSONObject().apply {
            put("packs", JSONArray(packs.map { JSONObject().put("path", it.path).put("langs", JSONArray(it.languages)) }))
            put("vad", file(Catalog.vad).absolutePath)
            file(Catalog.para).takeIf { it.exists() }?.let { put("para", it.absolutePath) }
            file(Catalog.lidModel).takeIf { it.exists() }?.let { put("lid", it.absolutePath) }
            put("candidates", JSONArray(candidates))
            put("start_lang", requested ?: startLanguage(settings, candidates.ifEmpty { installedLangs }))
            put("threads", Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            // The simple search, as in tinyasr's own demo: on unclear speech the wide one leaves out whole phrases
            // (38 instead of 46 % wrong words, measured with synthetic voices). But only the wide one heeds the
            // user's own words.
            put("beam", if (settings.words.isEmpty()) 1 else 4)
            put("low_cpu", false)
            put("words", JSONArray(settings.words))
        }.toString()
    }

    /** Where a session starts before language ID speaks: the last language heard, else the phone's own language. */
    private fun startLanguage(settings: Settings, pool: List<String>): String {
        settings.lastLanguage.takeIf { it in pool }?.let { return it }
        val locales = android.content.res.Resources.getSystem().configuration.locales
        for (i in 0 until locales.size()) matchLanguage(locales[i].toLanguageTag(), pool)?.let { return it }
        return pool.first()
    }

    companion object {
        /** An installed code for a BCP 47 tag such as "de-DE" or "en_US"; null if none matches. */
        fun matchLanguage(tag: String, installed: List<String>): String? {
            val t = tag.replace('_', '-')
            installed.firstOrNull { it.equals(t, ignoreCase = true) }?.let { return it }
            val base = Catalog.baseLanguage(t)
            return installed.firstOrNull { Catalog.baseLanguage(it) == base }
        }
    }
}
