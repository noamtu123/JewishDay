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
import java.io.IOException
import java.io.InputStream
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

/** Fetches a URL into a file, reporting bytes as they arrive; stops (throwing) when [stillWanted] turns false. */
fun interface PackDownloader {
    fun download(url: String, target: File, onBytes: (Long) -> Unit, stillWanted: () -> Boolean)
}

/** [PackDownloader] over plain HttpURLConnection, following GitHub's redirect to its download host. */
class HttpPackDownloader @Inject constructor() : PackDownloader {
    override fun download(url: String, target: File, onBytes: (Long) -> Unit, stillWanted: () -> Boolean) {
        var location = url
        repeat(MaxRedirects) {
            val connection = URL(location).openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TimeoutMillis
            connection.readTimeout = TimeoutMillis
            try {
                when (val code = connection.responseCode) {
                    in 300..399 -> location = URL(URL(location), connection.getHeaderField("Location")).toString()
                    HttpURLConnection.HTTP_OK -> {
                        connection.inputStream.use { input -> target.outputStream().use { output -> copy(input, output, onBytes, stillWanted) } }
                        return
                    }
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
    }
}

private fun copy(input: InputStream, output: java.io.OutputStream, onBytes: (Long) -> Unit, stillWanted: () -> Boolean) {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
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
 * The commentary packs on this phone: which are installed, downloading or failed, and getting, checking and
 * unpacking them. A pack is downloaded to a temporary file, its SHA-256 checked against the manifest, unpacked
 * into a temporary folder, and only then renamed into place, so a pack is either whole or absent; whatever a
 * process death leaves half-done is cleared at the next start. Work runs in the application's scope, so it goes on
 * when the reader or Settings is left.
 */
class CommentaryPackStore(
    val manifest: CommentaryManifest,
    private val root: File,
    private val downloader: PackDownloader,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val baseUrl: () -> String,
) {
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
            // A download or unpacking a process death cut short leaves only these.
            root.listFiles()?.filter { it.name.startsWith(TempPrefix) }?.forEach { it.deleteRecursively() }
            measure()
        }
    }

    private fun measure() {
        _usedBytes.value = manifest.packs.filter { states.value[it.id] == PackState.Installed }
            .sumOf { pack -> File(root, pack.id).walkBottomUp().filter(File::isFile).sumOf(File::length) }
    }

    private fun initialState(pack: CommentaryPack): PackState =
        if (File(File(root, pack.id), CompleteMarker).isFile) PackState.Installed else PackState.NotInstalled

    fun download(id: String) {
        val pack = manifest.pack(id) ?: return
        if (jobs[id]?.isActive == true || states.value[id] == PackState.Installed) return
        set(id, PackState.Downloading(0, pack.bytes))
        jobs[id] = scope.launch(io) {
            val file = File(root, "$TempPrefix${pack.id}.zip")
            try {
                root.mkdirs()
                val job = coroutineContext[Job]
                downloader.download(baseUrl() + pack.file, file, { received -> set(id, PackState.Downloading(received, pack.bytes)) }) {
                    job?.isActive != false
                }
                ensureActive()
                install(pack, file)
            } catch (cancelled: CancellationException) {
                set(id, PackState.NotInstalled)
                throw cancelled
            } catch (_: IOException) {
                set(id, PackState.Failed(PackFailure.Network))
            } finally {
                file.delete()
            }
        }
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        set(id, PackState.NotInstalled)
    }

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
            )
        }

        private const val ManifestAsset = "commentary-packs.tsv"
    }
}
