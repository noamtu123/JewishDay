// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import com.noamtu.jewishday.core.reader.CommentaryBundle
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.core.reader.CommentaryManifest
import com.noamtu.jewishday.core.reader.CommentaryPack
import com.noamtu.jewishday.core.reader.CommentaryRef
import com.noamtu.jewishday.testing.MainDispatcherRule
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The commentaries on the phone: the built-in ones, and each corpus's one download through every state it goes through,
 * with a downloader that stays on the phone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LearningTextsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val root = createTempDirectory("packs").toFile()

    @After
    fun cleanUp() {
        root.deleteRecursively()
    }

    /** A corpus's download: pack.txt, and a folder per commentary with its Berakhot. */
    private fun zip(id: String, works: List<String>, extra: Map<String, String> = emptyMap()): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val entries = mutableMapOf("pack.txt" to "$id\n")
            works.forEach { work ->
                entries["$work/Berakhot.txt"] = "<b>מאימתי</b> $work.\nמשעה שהכהנים.\n"
                entries["$work/Berakhot.idx"] = "2a:1\t0\t2\n"
                entries["$work/NOTICE.txt"] = "$work\n"
            }
            (entries + extra).forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private val bavli = zip("bavli", listOf("bavli-ritva", "bavli-ran"))
    private val mishnah = zip("mishnah", listOf("mishnah-yachin"))

    private fun pack(id: String, location: String, corpus: CommentaryCorpus = CommentaryCorpus.Bavli) = CommentaryPack(
        id = id, corpus = corpus, nameEn = id, nameHe = id, licence = "Public domain", licenceUrl = "",
        nonCommercial = false, location = location, books = 1, credit = "", creditHe = "",
    )

    private fun bundle(id: String, corpus: CommentaryCorpus, bytes: ByteArray, works: Int) =
        CommentaryBundle(id, corpus, "commentary-$id.zip", bytes.size.toLong(), 0, sha256(bytes), works)

    private val manifest = CommentaryManifest(
        "https://example.org/texts-2/",
        listOf(bundle("bavli", CommentaryCorpus.Bavli, bavli, 2), bundle("mishnah", CommentaryCorpus.Mishnah, mishnah, 1)),
        listOf(
            pack("bavli-rashi", CommentaryPack.BuiltIn),
            pack("bavli-ritva", "bavli"),
            pack("bavli-ran", "bavli"),
            pack("mishnah-yachin", "mishnah", CommentaryCorpus.Mishnah),
        ),
    )

    /** The app's assets: Rashi built in. */
    private val assets = mapOf(
        "commentary/bavli-rashi/Berakhot.txt" to "<b>מאימתי</b> רש״י.\n",
        "commentary/bavli-rashi/Berakhot.idx" to "2a:1\t0\t1\n",
    )

    /** Serves each download's bytes by its file name; records what was asked for. */
    private class FakeDownloader(private val files: Map<String, ByteArray>, private val fail: Boolean = false) : PackDownloader {
        val requested = mutableListOf<String>()

        override fun download(url: String, target: File, onBytes: (Long) -> Unit, stillWanted: () -> Boolean) {
            requested += url
            if (fail) throw IOException("offline")
            val data = files.getValue(url.substringAfterLast('/'))
            onBytes(data.size / 2L)
            if (!stillWanted()) throw kotlinx.coroutines.CancellationException("cancelled")
            target.writeBytes(data)
            onBytes(data.size.toLong())
        }
    }

    private val files = mapOf("commentary-bavli.zip" to bavli, "commentary-mishnah.zip" to mishnah)

    private fun TestScope.store(downloader: PackDownloader, manifest: CommentaryManifest = this@LearningTextsViewModelTest.manifest) =
        CommentaryPackStore(
            manifest = manifest,
            root = root,
            builtIn = { path -> assets[path] },
            downloader = downloader,
            scope = this,
            io = StandardTestDispatcher(testScheduler),
            baseUrl = { manifest.baseUrl },
        )

    private fun ref() = CommentaryRef(CommentaryCorpus.Bavli, "Berakhot", "2a:1")

    @Test
    fun aBuiltInCommentaryIsThereWithoutADownload() = runTest {
        val store = store(FakeDownloader(files))
        advanceUntilIdle()
        assertEquals(PackState.Installed, store.stateOf(manifest.pack("bavli-rashi")!!))
        assertEquals(listOf("<b>מאימתי</b> רש״י."), store.library.comments("bavli-rashi", ref()))
        // The others wait for their download.
        assertEquals(PackState.NotInstalled, store.stateOf(manifest.pack("bavli-ritva")!!))
        assertTrue(store.library.comments("bavli-ritva", ref()).isEmpty())
    }

    @Test
    fun aDownloadIsVerifiedUnpackedAndReadForEachOfItsCommentaries() = runTest {
        val downloader = FakeDownloader(files)
        val store = store(downloader)
        val viewModel = LearningTextsViewModel(store)
        assertEquals(listOf("bavli", "mishnah"), viewModel.uiState.value.rows.map { it.bundle.id })
        assertEquals(listOf("bavli-ritva", "bavli-ran"), viewModel.uiState.value.rows.first().contents.map { it.id })
        assertEquals(listOf("bavli-rashi"), viewModel.uiState.value.rows.first().builtIn.map { it.id })

        viewModel.download("bavli")
        assertEquals(PackState.Queued, viewModel.uiState.value.rows.first().state)
        advanceUntilIdle()

        assertEquals(PackState.Installed, viewModel.uiState.value.rows.first().state)
        assertEquals(1, viewModel.uiState.value.installed)
        assertEquals(listOf("https://example.org/texts-2/commentary-bavli.zip"), downloader.requested)
        assertTrue(viewModel.uiState.value.usedBytes > 0)
        assertEquals(listOf("<b>מאימתי</b> bavli-ritva.", "משעה שהכהנים."), store.library.comments("bavli-ritva", ref()))
        assertEquals(PackState.Installed, store.stateOf(manifest.pack("bavli-ran")!!))
        // Nothing half-done is left beside it.
        assertEquals(listOf("bavli"), root.list()!!.toList())
    }

    @Test
    fun noConnectionIsAFailureThatCanBeRetried() = runTest {
        val viewModel = LearningTextsViewModel(store(FakeDownloader(files, fail = true)))
        viewModel.download("bavli")
        advanceUntilIdle()
        assertEquals(PackState.Failed(PackFailure.Network), viewModel.uiState.value.rows.first().state)
        assertFalse(File(root, "bavli").exists())
    }

    @Test
    fun aLostConnectionKeepsWhatArrivedAndTheNextTryGoesOnFromThere() = runTest {
        var offline = true
        val offsets = mutableListOf<Long>()
        // Sends half and drops the line the first time; on the next try, sends the rest after what the file holds.
        val downloader = PackDownloader { _, target, onBytes, _ ->
            offsets += if (target.isFile) target.length() else 0L
            if (offline) {
                target.writeBytes(bavli.copyOf(bavli.size / 2))
                offline = false
                throw IOException("connection lost")
            }
            target.appendBytes(bavli.copyOfRange(target.length().toInt(), bavli.size))
            onBytes(bavli.size.toLong())
        }
        val viewModel = LearningTextsViewModel(store(downloader))
        viewModel.download("bavli")
        advanceUntilIdle()
        assertEquals(PackState.Failed(PackFailure.Network), viewModel.uiState.value.rows.first().state)
        viewModel.download("bavli")
        advanceUntilIdle()
        assertEquals(PackState.Installed, viewModel.uiState.value.rows.first().state)
        assertEquals(listOf(0L, bavli.size / 2L), offsets)
        assertEquals(listOf("bavli"), root.list()!!.toList())
    }

    @Test
    fun aDamagedFileIsRefused() = runTest {
        val viewModel = LearningTextsViewModel(store(FakeDownloader(mapOf("commentary-bavli.zip" to mishnah))))
        viewModel.download("bavli")
        advanceUntilIdle()
        assertEquals(PackState.Failed(PackFailure.Checksum), viewModel.uiState.value.rows.first().state)
        assertFalse(File(root, "bavli").exists())
    }

    @Test
    fun aDownloadThatWouldWriteOutsideItsCommentariesIsRefused() = runTest {
        val sneaky = zip("bavli", listOf("bavli-ritva"), mapOf("elsewhere/x.txt" to "x"))
        val sneakyManifest = manifest.copy(bundles = listOf(bundle("bavli", CommentaryCorpus.Bavli, sneaky, 2)))
        val store = store(FakeDownloader(mapOf("commentary-bavli.zip" to sneaky)), sneakyManifest)
        store.download("bavli")
        advanceUntilIdle()
        assertEquals(PackState.Failed(PackFailure.Storage), store.states.value["bavli"])
        assertFalse(File(root, "bavli").exists())
    }

    @Test
    fun cancellingStopsTheDownloadAndLeavesNothing() = runTest {
        val viewModel = LearningTextsViewModel(store(FakeDownloader(files)))
        viewModel.download("bavli")
        viewModel.cancel("bavli")
        advanceUntilIdle()
        assertEquals(PackState.NotInstalled, viewModel.uiState.value.rows.first().state)
        assertTrue(root.list().isNullOrEmpty())
    }

    @Test
    fun removingDeletesTheDownload() = runTest {
        val store = store(FakeDownloader(files))
        val viewModel = LearningTextsViewModel(store)
        viewModel.download("bavli")
        advanceUntilIdle()
        viewModel.remove("bavli")
        advanceUntilIdle()
        assertEquals(PackState.NotInstalled, viewModel.uiState.value.rows.first().state)
        assertEquals(0L, viewModel.uiState.value.usedBytes)
        assertFalse(File(root, "bavli").exists())
        assertTrue(store.library.comments("bavli-ritva", ref()).isEmpty())
    }

    @Test
    fun anInstalledDownloadIsSeenAgainAfterARestartAndWhatAnEarlierVersionLeftIsCleared() = runTest {
        store(FakeDownloader(files)).download("bavli")
        advanceUntilIdle()
        // A pack per commentary, as an earlier version kept them, and a process death in the middle of unpacking.
        File(root, "bavli-rashi").mkdirs()
        File(root, ".partial-mishnah").mkdirs()
        val again = store(FakeDownloader(files))
        advanceUntilIdle()
        assertEquals(PackState.Installed, again.states.value["bavli"])
        assertEquals(listOf("bavli"), root.list()!!.toList())
    }

    @Test
    fun downloadsAskedForTogetherAllArrive() = runTest {
        val downloader = FakeDownloader(files)
        val viewModel = LearningTextsViewModel(store(downloader))
        viewModel.download("bavli")
        viewModel.download("mishnah")
        assertEquals(listOf(PackState.Queued, PackState.Queued), viewModel.uiState.value.rows.map { it.state })
        advanceUntilIdle()
        assertEquals(listOf(PackState.Installed, PackState.Installed), viewModel.uiState.value.rows.map { it.state })
        assertEquals(2, downloader.requested.size)
    }

    @Test
    fun aDeveloperInstallsADownloadFromAFileOnlyIfItIsTheManifestsOwn() = runTest {
        val store = store(FakeDownloader(files))
        assertNull(store.installFromStream(zip("other", listOf("x")).inputStream()))
        assertEquals("mishnah", store.installFromStream(mishnah.inputStream()))
        assertEquals(PackState.Installed, store.states.value["mishnah"])
    }

    @Test
    fun aListPutsTheMostLearnedFirstAndTheRestByName() {
        val packs = listOf("bavli-zeta", "bavli-tosafot", "bavli-alpha", "bavli-rashi").map { pack(it, "bavli") }
        assertEquals(
            listOf("bavli-rashi", "bavli-tosafot", "bavli-alpha", "bavli-zeta"),
            orderedPacks(packs, { it }, { it.id.removePrefix("bavli-") }, java.util.Locale.ENGLISH).map { it.id },
        )
    }
}
