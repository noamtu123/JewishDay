// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import com.noamtu.jewishday.core.reader.CommentaryLibrary
import com.noamtu.jewishday.core.reader.CommentaryManifest
import com.noamtu.jewishday.core.reader.CommentaryPack
import com.noamtu.jewishday.di.ApplicationScope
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
import kotlinx.coroutines.withContext

/** Where one pack stands on this phone. */
@Immutable
sealed interface PackState {
    data object NotInstalled : PackState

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
 * Packs built into the APK: only a test build has any (built with -PbundleCommentaryPacks; see
 * tools/learning-texts/README.md), to try the reader's commentary before the packs are published.
 */
interface BundledPacks {
    /** The pack files (as the manifest names them, "bavli-rashi.zip") in the APK. */
    val files: Set<String>

    fun open(file: String): InputStream

    object None : BundledPacks {
        override val files: Set<String> = emptySet()

        override fun open(file: String): InputStream = throw IOException("No packs are built in")
    }
}

/**
 * The commentary packs on this phone: which are installed, downloading or failed, and getting, checking and
 * unpacking them. A pack is downloaded to a temporary file named by its SHA-256, checked against the manifest,
 * unpacked into a temporary folder, and only then renamed into place, so a pack is either whole or absent. A download
 * a lost connection or a process death cuts short keeps what it got and goes on from there next time; a cancelled
 * one, or one that turns out damaged, starts again. Work runs in the application's scope, so it goes on when the
 * reader or Settings is left. Packs built into a test build ([bundled]) are installed from the APK at start, the same
 * way, and cannot be removed.
 */
class CommentaryPackStore(
    val manifest: CommentaryManifest,
    private val root: File,
    private val downloader: PackDownloader,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val baseUrl: () -> String,
    private val bundled: BundledPacks = BundledPacks.None,
) {
    /** The packs built into this (test) build. */
    val bundledIds: Set<String> = manifest.packs.filter { it.file in bundled.files }.map { it.id }.toSet()

    /** Reads the installed packs (a pack's files are at "<id>/<book>.txt"). */
    val library = CommentaryLibrary { path -> File(root, path).takeIf(File::isFile)?.readText() }

    private val _states = MutableStateFlow(manifest.packs.associate { it.id to initialState(it) })
    val states: StateFlow<Map<String, PackState>> = _states.asStateFlow()

    private val _usedBytes = MutableStateFlow(0L)

    /** Bytes the installed packs take on this phone. */
    val usedBytes: StateFlow<Long> = _usedBytes.asStateFlow()

    private val jobs = mutableMapOf<String, Job>()

    init {
        scope.launch(io) {
            // Unpacking a process death cut short leaves a folder; a download, the file it got so far, which is kept
            // to resume, unless it belongs to no pack of this manifest.
            val resumable = manifest.packs.map { partialName(it) }.toSet()
            root.listFiles()?.filter { it.name.startsWith(TempPrefix) && it.name !in resumable }?.forEach { it.deleteRecursively() }
            measure()
            installBundled()
        }
    }

    private fun measure() {
        _usedBytes.value = manifest.packs.filter { states.value[it.id] == PackState.Installed }
            .sumOf { pack -> File(root, pack.id).walkBottomUp().filter(File::isFile).sumOf(File::length) }
    }

    /** Unpacks each built-in pack that is not yet installed as this very file. */
    private fun installBundled() {
        manifest.packs.filter { it.id in bundledIds }.forEach { pack ->
            val marker = File(File(root, pack.id), CompleteMarker)
            if (marker.isFile && marker.readText() == pack.sha256) return@forEach
            set(pack.id, PackState.Installing)
            root.mkdirs()
            val file = File(root, "${TempPrefix}bundled-${pack.id}.zip")
            try {
                bundled.open(pack.file).use { input -> file.outputStream().use { input.copyTo(it) } }
                install(pack, file)
            } catch (_: IOException) {
                set(pack.id, PackState.Failed(PackFailure.Storage))
            } finally {
                file.delete()
            }
        }
    }

    private fun initialState(pack: CommentaryPack): PackState =
        if (File(File(root, pack.id), CompleteMarker).isFile) PackState.Installed else PackState.NotInstalled

    fun download(id: String) {
        val pack = manifest.pack(id) ?: return
        if (jobs[id]?.isActive == true || states.value[id] == PackState.Installed) return
        val file = File(root, partialName(pack))
        set(id, PackState.Downloading(if (file.isFile) file.length() else 0, pack.bytes))
        jobs[id] = scope.launch(io) {
            try {
                root.mkdirs()
                val job = coroutineContext[Job]
                downloader.download(baseUrl() + pack.file, file, { received -> set(id, PackState.Downloading(received, pack.bytes)) }) {
                    job?.isActive != false
                }
                ensureActive()
                install(pack, file)
                file.delete()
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
        set(id, PackState.NotInstalled)
    }

    private fun partialName(pack: CommentaryPack) = "$TempPrefix${pack.sha256}.zip"

    fun remove(id: String) {
        // A built-in pack would only be unpacked again at the next start.
        if (id in bundledIds) return
        jobs.remove(id)?.cancel()
        scope.launch(io) {
            File(root, id).deleteRecursively()
            library.forget(id)
            set(id, PackState.NotInstalled)
            measure()
        }
    }

    /**
     * Installs a pack from a file the developer picked: it must be one of the manifest's packs, byte for byte. Returns
     * the pack's id, or null if it matches none.
     */
    suspend fun installFromStream(input: InputStream): String? = withContext(io) {
        root.mkdirs()
        val file = File(root, "${TempPrefix}picked.zip")
        try {
            input.use { source -> file.outputStream().use { output -> source.copyTo(output) } }
            val digest = sha256(file)
            val pack = manifest.packs.firstOrNull { it.sha256 == digest } ?: return@withContext null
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
                    // Flat names only: nothing in a pack may write outside its folder.
                    require(!entry.isDirectory && '/' !in entry.name && '\\' !in entry.name && entry.name != "..") { "Bad entry ${entry.name}" }
                    File(unpacked, entry.name).outputStream().use { zip.copyTo(it) }
                }
            }
            require(File(unpacked, "pack.txt").readText().trim() == pack.id) { "The archive is another pack" }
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

    /** A developer's own address for the pack files (a local server, say), or blank for the release. */
    var baseUrlOverride: String
        get() = preferences.getString(BaseUrlKey, "").orEmpty()
        set(value) = preferences.edit { putString(BaseUrlKey, value.trim()) }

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
        ): CommentaryPackStore {
            val manifest = CommentaryManifest.parse(context.assets.open(ManifestAsset).bufferedReader().use { it.readText() })
            return CommentaryPackStore(
                manifest = manifest,
                // Not backed up: packs are downloads, fetched again on a new phone.
                root = File(context.noBackupFilesDir, "commentary"),
                downloader = downloader,
                scope = scope,
                io = Dispatchers.IO,
                baseUrl = {
                    settings.baseUrlOverride.ifBlank { manifest.baseUrl }.let { if (it.endsWith("/")) it else "$it/" }
                },
                bundled = AssetPacks(context),
            )
        }

        private const val ManifestAsset = "commentary-packs.tsv"
    }
}

/** Packs in the APK's assets, under commentary-bundled/: none, unless the build was made with -PbundleCommentaryPacks. */
private class AssetPacks(private val context: Context) : BundledPacks {
    override val files: Set<String> = context.assets.list(Folder).orEmpty().toSet()

    override fun open(file: String): InputStream = context.assets.open("$Folder/$file")

    private companion object {
        const val Folder = "commentary-bundled"
    }
}
