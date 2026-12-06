// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import com.noamtu.jewishday.core.reader.CommentaryLibrary
import com.noamtu.jewishday.core.reader.CommentaryManifest
import com.noamtu.jewishday.core.reader.CommentaryPack
import com.noamtu.jewishday.core.reader.DirectoryTextStore
import com.noamtu.jewishday.core.reader.PackTier
import com.noamtu.jewishday.core.reader.TextStore
import com.noamtu.jewishday.di.ApplicationScope
import com.noamtu.jewishday.feature.reader.AssetTextStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Where one pack stands on this phone. */
@Immutable
sealed interface PackState {
    data object NotInstalled : PackState

    /** Asked for, waiting for one of the downloads ahead of it to finish. */
    data object Queued : PackState

    /** [received] of [total] bytes so far. */
    data class Downloading(val received: Long, val total: Long) : PackState {
        val percent: Int get() = if (total > 0) ((received * 100) / total).toInt().coerceIn(0, 100) else 0
    }

    data object Installing : PackState

    data object Installed : PackState

    data class Failed(val reason: PackFailure) : PackState
}

/** Why a download did not install. */
enum class PackFailure {
    /** No connection, or the server did not give the file. */
    Network,

    /** The file arrived but is not the one the manifest names (its SHA-256 differs). */
    Checksum,

    /** It could not be unpacked or stored (the phone may be out of space). */
    Storage,
}

/**
 * Fetches a URL into a file, reporting the file's size as bytes arrive; stops (throwing) when [stillWanted] turns
 * false. A [target] that already holds the start of the file is continued, where the server allows it.
 */
fun interface PackDownloader {
    fun download(url: String, target: File, onBytes: (Long) -> Unit, stillWanted: () -> Boolean)
}

/**
 * [PackDownloader] over plain HttpURLConnection, following GitHub's redirect to its download host. A download cut
 * short is resumed with an HTTP Range request; a server that answers with the whole file instead (200) gets it
 * written from the start, and one that says the range is past the end (416) means the file is already complete.
 * Either way the caller checks the SHA-256 of what results.
 */
class HttpPackDownloader @Inject constructor() : PackDownloader {
    override fun download(url: String, target: File, onBytes: (Long) -> Unit, stillWanted: () -> Boolean) {
        var location = url
        val have = if (target.isFile) target.length() else 0L
        repeat(MaxRedirects) {
            val connection = URL(location).openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TimeoutMillis
            connection.readTimeout = TimeoutMillis
            if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")
            try {
                when (val code = connection.responseCode) {
                    in 300..399 -> location = URL(URL(location), connection.getHeaderField("Location")).toString()
                    HttpURLConnection.HTTP_PARTIAL -> {
                        // Only a range that starts exactly where the file stops is appended; anything else is
                        // dropped, so the next try starts from nothing.
                        val from = connection.getHeaderField("Content-Range")?.let(ContentRangeStart::find)?.groupValues?.get(1)?.toLongOrNull()
                        if (from != have) {
                            target.delete()
                            throw IOException("Range $from does not continue $have bytes")
                        }
                        onBytes(have)
                        connection.inputStream.use { input ->
                            FileOutputStream(target, true).use { output -> copy(input, output, have, onBytes, stillWanted) }
                        }
                        return
                    }
                    HttpURLConnection.HTTP_OK -> {
                        connection.inputStream.use { input -> target.outputStream().use { output -> copy(input, output, 0, onBytes, stillWanted) } }
                        return
                    }
                    RangeNotSatisfiable -> if (have > 0) return else throw IOException("HTTP 416 for $location")
                    else -> throw IOException("HTTP $code for $location")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects for $url")
    }

    private companion object {
        const val MaxRedirects = 5
        const val TimeoutMillis = 30_000
        const val RangeNotSatisfiable = 416
        val ContentRangeStart = Regex("""bytes (\d+)-""")
    }
}

private fun copy(input: InputStream, output: OutputStream, start: Long, onBytes: (Long) -> Unit, stillWanted: () -> Boolean) {
    val buffer = ByteArray(64 * 1024)
    var total = start
    while (true) {
        if (!stillWanted()) throw CancellationException("Download cancelled")
        val read = input.read(buffer)
        if (read < 0) break
        output.write(buffer, 0, read)
        total += read
        onBytes(total)
    }
}

/**
 * The commentaries on this phone: those built into the app, read from its assets ([builtIn], at
 * "commentary/<pack>/…"), and each one downloaded, which is installed, waiting, downloading or failed. A commentary is
 * downloaded to a temporary file named by its SHA-256, checked against the manifest, unpacked into a temporary folder
 * and only then renamed into place, so it is either whole or absent. One a lost connection or a process death cuts
 * short keeps what it got and goes on from there next time; a cancelled one, or one that turns out damaged, starts
 * again. Removing one frees its space. Work runs in the application's scope, so it goes on when the screen it was
 * started from is left.
 */
class CommentaryPackStore(
    val manifest: CommentaryManifest,
    private val root: File,
    private val builtIn: TextStore,
    private val downloader: PackDownloader,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val baseUrl: () -> String,
) {
    private val downloaded = DirectoryTextStore(root)

    /** Reads the commentaries, wherever each is ("<pack>/<book>…"). */
    val library = CommentaryLibrary(
        object : TextStore {
            override fun read(path: String): String? = storeOf(path)?.read(where(path))

            override fun bytes(path: String, offset: Long, length: Int): ByteArray? = storeOf(path)?.bytes(where(path), offset, length)
        },
    )

    private fun storeOf(path: String): TextStore? = manifest.pack(path.substringBefore('/'))?.let { if (it.builtIn) builtIn else downloaded }

    private fun where(path: String): String =
        if (manifest.pack(path.substringBefore('/'))?.builtIn == true) "$BuiltInFolder/$path" else path

    // The built-in works for the page (PackTier.Margin) the reader shows, as they were switched on: an id a line.
    private val shownFile = File(root, ShownFile)

    private val _states = MutableStateFlow(manifest.packs.filter { it.tier != PackTier.Basic }.associate { it.id to initialState(it) })

    /**
     * Where each commentary that is not always shown (by its id) stands: a downloadable one, as its download is; a
     * built-in one for the page, [PackState.Installed] while it is switched on for the reader.
     */
    val states: StateFlow<Map<String, PackState>> = _states.asStateFlow()

    private val _usedBytes = MutableStateFlow(0L)

    /** Bytes the downloaded commentaries take on this phone (the built-in ones are part of the app). */
    val usedBytes: StateFlow<Long> = _usedBytes.asStateFlow()

    private val jobs = mutableMapOf<String, Job>()

    // Downloads asked for at once go a few at a time.
    private val slots = Semaphore(MaxDownloads)

    init {
        scope.launch(io) {
            // Kept: each commentary's folder, and the start of one cut short. Anything else is left from an earlier
            // version (a download per corpus) or a process death in the middle of unpacking.
            val keep = manifest.packs.filterNot { it.builtIn }.flatMap { listOf(it.id, partialName(it)) }.toSet() + ShownFile
            root.listFiles()?.filter { it.name !in keep }?.forEach { it.deleteRecursively() }
            measure()
        }
    }

    /** Where [pack] stands: one built in and shown is always there; another, as its download (or its switch) is. */
    fun stateOf(pack: CommentaryPack, states: Map<String, PackState> = this.states.value): PackState =
        if (pack.tier == PackTier.Basic) PackState.Installed else states[pack.id] ?: PackState.NotInstalled

    private fun measure() {
        _usedBytes.value = manifest.packs.filter { !it.builtIn && states.value[it.id] == PackState.Installed }
            .sumOf { pack -> File(root, pack.id).walkBottomUp().filter(File::isFile).sumOf(File::length) }
    }

    private fun initialState(pack: CommentaryPack): PackState {
        val here = if (pack.builtIn) pack.id in shown() else File(File(root, pack.id), CompleteMarker).isFile
        return if (here) PackState.Installed else PackState.NotInstalled
    }

    private fun shown(): Set<String> = if (shownFile.isFile) shownFile.readLines().toSet() else emptySet()

    /** Shows a built-in work for the page in the reader too, or stops showing it. */
    fun show(id: String, shown: Boolean) {
        if (manifest.pack(id)?.tier != PackTier.Margin) return
        set(id, if (shown) PackState.Installed else PackState.NotInstalled)
        scope.launch(io) {
            // The switches as they are when written, so the last write holds the last word.
            synchronized(shownFile) {
                val ids = states.value.filter { (key, state) -> manifest.pack(key)?.tier == PackTier.Margin && state == PackState.Installed }.keys
                root.mkdirs()
                shownFile.writeText(ids.sorted().joinToString("") { "$it\n" })
            }
        }
    }

    /** Downloads a commentary; it waits its turn when [MaxDownloads] are already under way. */
    fun download(id: String) {
        val pack = manifest.pack(id)?.takeUnless { it.builtIn } ?: return
        if (jobs[id]?.isActive == true || states.value[id] == PackState.Installed) return
        val file = File(root, partialName(pack))
        set(id, PackState.Queued)
        jobs[id] = scope.launch(io) {
            try {
                slots.withPermit {
                    set(id, PackState.Downloading(if (file.isFile) file.length() else 0, pack.bytes))
                    root.mkdirs()
                    val job = coroutineContext[Job]
                    downloader.download(baseUrl() + pack.file, file, { received -> set(id, PackState.Downloading(received, pack.bytes)) }) {
                        job?.isActive != false
                    }
                    ensureActive()
                    install(pack, file)
                    file.delete()
                }
            } catch (cancelled: CancellationException) {
                // Cancelled on purpose: nothing is kept.
                file.delete()
                set(id, PackState.NotInstalled)
                throw cancelled
            } catch (_: IOException) {
                // What arrived is kept, and the next try goes on from there.
                set(id, PackState.Failed(PackFailure.Network))
            }
        }
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        manifest.pack(id)?.let { File(root, partialName(it)).delete() }
        if (id in states.value) set(id, PackState.NotInstalled)
    }

    private fun partialName(pack: CommentaryPack) = "$TempPrefix${pack.sha256}.zip"

    fun remove(id: String) {
        jobs.remove(id)?.cancel()
        scope.launch(io) {
            File(root, id).deleteRecursively()
            library.forget(id)
            set(id, PackState.NotInstalled)
            measure()
        }
    }

    /**
     * Installs a commentary from a file the developer picked: it must be one of the manifest's, byte for byte. Returns
     * its id, or null if it matches none.
     */
    suspend fun installFromStream(input: InputStream): String? = withContext(io) {
        root.mkdirs()
        val file = File(root, "${TempPrefix}picked.zip")
        try {
            input.use { source -> file.outputStream().use { output -> source.copyTo(output) } }
            val digest = sha256(file)
            val pack = manifest.packs.firstOrNull { !it.builtIn && it.sha256 == digest } ?: return@withContext null
            set(pack.id, PackState.Installing)
            install(pack, file)
            pack.id
        } finally {
            file.delete()
        }
    }

    private fun install(pack: CommentaryPack, file: File) {
        set(pack.id, PackState.Installing)
        if (sha256(file) != pack.sha256) {
            // Damaged, or resumed onto something else: the next try starts from nothing.
            file.delete()
            set(pack.id, PackState.Failed(PackFailure.Checksum))
            return
        }
        val unpacked = File(root, "$TempPrefix${pack.id}")
        try {
            unpacked.deleteRecursively()
            unpacked.mkdirs()
            ZipInputStream(file.inputStream().buffered()).use { zip ->
                generateSequence { zip.nextEntry }.forEach { entry ->
                    // Flat names only: nothing in a commentary's file may write outside its folder.
                    require(!entry.isDirectory && '/' !in entry.name && '\\' !in entry.name && entry.name != "..") { "Bad entry ${entry.name}" }
                    File(unpacked, entry.name).outputStream().use { zip.copyTo(it) }
                }
            }
            require(File(unpacked, "pack.txt").readText().trim() == pack.id) { "The archive is another commentary" }
            File(unpacked, CompleteMarker).writeText(pack.sha256)
            val target = File(root, pack.id)
            target.deleteRecursively()
            if (!unpacked.renameTo(target)) throw IOException("Could not move ${pack.id} into place")
            library.forget(pack.id)
            set(pack.id, PackState.Installed)
            measure()
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            unpacked.deleteRecursively()
            set(pack.id, PackState.Failed(PackFailure.Storage))
        }
    }

    private fun set(id: String, state: PackState) = _states.update { it + (id to state) }

    companion object {
        /** How many downloads run at once; the others queue. */
        const val MaxDownloads = 2

        /** The assets folder the built-in commentaries are in. */
        const val BuiltInFolder = "commentary"
        private const val ShownFile = "shown.txt"
        private const val TempPrefix = ".partial-"
        private const val CompleteMarker = ".complete"

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/** Where packs are fetched from: the manifest's release, unless the developer tools point elsewhere. */
@Singleton
class CommentarySettings @Inject constructor(@ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences("commentary", Context.MODE_PRIVATE)

    private val _baseUrl = MutableStateFlow(preferences.getString(BaseUrlKey, "").orEmpty())

    /** [baseUrlOverride] as it changes, so the developer tools show a reset at once. */
    val baseUrl: StateFlow<String> = _baseUrl.asStateFlow()

    /** A developer's own address for the pack files (a local server, say), or blank for the release. */
    var baseUrlOverride: String
        get() = _baseUrl.value
        set(value) {
            preferences.edit { putString(BaseUrlKey, value.trim()) }
            _baseUrl.value = value.trim()
        }

    private companion object {
        const val BaseUrlKey = "base_url_override"
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class CommentaryModule {
    @Binds
    abstract fun bindPackDownloader(downloader: HttpPackDownloader): PackDownloader

    companion object {
        @Provides
        @Singleton
        fun provideCommentaryPackStore(
            @ApplicationContext context: Context,
            downloader: PackDownloader,
            @ApplicationScope scope: CoroutineScope,
            settings: CommentarySettings,
            assets: AssetTextStore,
        ): CommentaryPackStore {
            val manifest = CommentaryManifest.parse(context.assets.open(ManifestAsset).bufferedReader().use { it.readText() })
            return CommentaryPackStore(
                manifest = manifest,
                // Not backed up: packs are downloads, fetched again on a new phone.
                root = File(context.noBackupFilesDir, "commentary"),
                builtIn = assets,
                downloader = downloader,
                scope = scope,
                io = Dispatchers.IO,
                baseUrl = {
                    settings.baseUrlOverride.ifBlank { manifest.baseUrl }.let { if (it.endsWith("/")) it else "$it/" }
                },
            )
        }

        private const val ManifestAsset = "commentary-packs.tsv"
    }
}
