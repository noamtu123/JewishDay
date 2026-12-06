// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.core.reader.CommentaryManifest
import com.noamtu.jewishday.core.reader.CommentaryPack
import com.noamtu.jewishday.core.reader.CommentaryRef
import com.noamtu.jewishday.core.reader.PackTier
import com.noamtu.jewishday.core.reader.TextStore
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
 * The commentaries on the phone: the built-in ones, and each other one's own download through every state it goes
 * through, alone or with the rest of its corpus's pack, with a downloader that stays on the phone.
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

    /** A commentary's download: pack.txt naming it, and its Berakhot, flat. */
    private fun zip(id: String, extra: Map<String, String> = emptyMap()): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val entries = mapOf(
                "pack.txt" to "$id\n",
                "Berakhot.txt" to "<b>מאימתי</b> $id.\nמשעה שהכהנים.\n",
                "Berakhot.idx" to "2a:1\t0\t2\n",
                "NOTICE.txt" to "$id\n",
            )
            (entries + extra).forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private val ritva = zip("bavli-ritva")
    private val ran = zip("bavli-ran")
    private val meiri = zip("bavli-meiri")
    private val yachin = zip("mishnah-yachin")

    private fun pack(id: String, tier: PackTier, data: ByteArray? = null, corpus: CommentaryCorpus = CommentaryCorpus.Bavli) = CommentaryPack(
        id = id, corpus = corpus, nameEn = id, nameHe = id, licence = "Public domain", licenceHe = "נחלת הכלל", licenceUrl = "", nonCommercial = false,
        tier = tier, file = if (data == null) "" else "$id.zip", bytes = data?.size?.toLong() ?: 0, sha256 = data?.let(::sha256) ?: "",
        books = 1, credit = "", creditHe = "",
    )

    private val manifest = CommentaryManifest(
        "https://example.org/texts-3/",
        listOf(
            pack("bavli-rashi", PackTier.Basic),
            pack("bavli-gilyon-hashas", PackTier.Margin),
            pack("bavli-ritva", PackTier.Simple, ritva),
            pack("bavli-ran", PackTier.Simple, ran),
            pack("bavli-meiri", PackTier.Extended, meiri),
            pack("mishnah-yachin", PackTier.Simple, yachin, CommentaryCorpus.Mishnah),
        ),
    )

    /** The app's assets: Rashi built in, and the Gilyon HaShas for the page. */
    private val assets = mapOf(
        "commentary/bavli-rashi/Berakhot.txt" to "<b>מאימתי</b> רש״י.\n",
        "commentary/bavli-rashi/Berakhot.idx" to "2a:1\t0\t1\n",
        "commentary/bavli-gilyon-hashas/Berakhot.txt" to "גליון.\n",
        "commentary/bavli-gilyon-hashas/Berakhot.idx" to "2a:1\t0\t1\n",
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

    private val files = mapOf("bavli-ritva.zip" to ritva, "bavli-ran.zip" to ran, "bavli-meiri.zip" to meiri, "mishnah-yachin.zip" to yachin)

    private fun TestScope.store(downloader: PackDownloader, manifest: CommentaryManifest = this@LearningTextsViewModelTest.manifest) =
        CommentaryPackStore(
            manifest = manifest,
            root = root,
            builtIn = TextStore { path -> assets[path] },
            downloader = downloader,
            scope = this,
            io = StandardTestDispatcher(testScheduler),
            baseUrl = { manifest.baseUrl },
        )

    private fun ref() = CommentaryRef(CommentaryCorpus.Bavli, "Berakhot", "2a:1")

    private fun LearningTextsViewModel.bavli() = uiState.value.rows.first { it.corpus == CommentaryCorpus.Bavli }

    private fun CorpusRow.stateOf(id: String) = downloadable.first { it.pack.id == id }.state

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
    fun eachCorpusListsItsCommentariesByTier() = runTest {
        val row = LearningTextsViewModel(store(FakeDownloader(files))).bavli()
        assertEquals(listOf("bavli-rashi"), row.builtIn.map { it.id })
        assertEquals(listOf("bavli-gilyon-hashas"), row.margin.map { it.pack.id })
        assertEquals(listOf("bavli-ritva", "bavli-ran"), row.simple.map { it.pack.id })
        assertEquals(listOf("bavli-meiri"), row.extended.map { it.pack.id })
        assertEquals((ritva.size + ran.size).toLong(), row.missingBytes(PackTier.Simple))
        // The extended pack is everything.
        assertEquals((ritva.size + ran.size + meiri.size).toLong(), row.missingBytes(PackTier.Extended))
    }

    @Test
    fun aWorkBuiltInForThePageIsInTheReaderOnlyOnceSwitchedOnAndStaysSo() = runTest {
        val gilyon = manifest.pack("bavli-gilyon-hashas")!!
        val store = store(FakeDownloader(files))
        advanceUntilIdle()
        // Readable for the page, but not shown in the reader.
        assertEquals(listOf("גליון."), store.library.comments(gilyon.id, ref()))
        assertEquals(PackState.NotInstalled, store.stateOf(gilyon))
        val viewModel = LearningTextsViewModel(store)
        viewModel.show(gilyon.id, true)
        advanceUntilIdle()
        assertEquals(PackState.Installed, viewModel.bavli().margin.single().state)
        // Not a download: nothing counted, and the switch outlives the store.
        assertEquals(0, viewModel.uiState.value.installed)
        assertEquals(PackState.Installed, store(FakeDownloader(files)).stateOf(gilyon))
        viewModel.show(gilyon.id, false)
        advanceUntilIdle()
        assertEquals(PackState.NotInstalled, store(FakeDownloader(files)).stateOf(gilyon))
    }

    @Test
    fun aDownloadIsVerifiedUnpackedAndRead() = runTest {
        val downloader = FakeDownloader(files)
        val store = store(downloader)
        val viewModel = LearningTextsViewModel(store)

        viewModel.download("bavli-meiri")
        assertEquals(PackState.Queued, viewModel.bavli().stateOf("bavli-meiri"))
        advanceUntilIdle()

        assertEquals(PackState.Installed, viewModel.bavli().stateOf("bavli-meiri"))
        assertEquals(1, viewModel.uiState.value.installed)
        assertEquals(listOf("https://example.org/texts-3/bavli-meiri.zip"), downloader.requested)
        assertTrue(viewModel.uiState.value.usedBytes > 0)
        assertEquals(listOf("<b>מאימתי</b> bavli-meiri.", "משעה שהכהנים."), store.library.comments("bavli-meiri", ref()))
        // Nothing half-done is left beside it.
        assertEquals(listOf("bavli-meiri"), root.list()!!.toList())
    }

    @Test
    fun thePackDownloadsEachOfItsCommentariesAndRemovesThemTogether() = runTest {
        val downloader = FakeDownloader(files)
        val viewModel = LearningTextsViewModel(store(downloader))
        viewModel.downloadPack(CommentaryCorpus.Bavli, PackTier.Simple)
        assertTrue(viewModel.bavli().packInProgress(PackTier.Simple))
        advanceUntilIdle()
        assertTrue(viewModel.bavli().packInstalled(PackTier.Simple))
        assertEquals(0L, viewModel.bavli().missingBytes(PackTier.Simple))
        // The simple pack only: not the extended commentary, not another corpus's.
        assertEquals(setOf("bavli-ritva.zip", "bavli-ran.zip"), downloader.requested.map { it.substringAfterLast('/') }.toSet())
        assertFalse(viewModel.bavli().packInstalled(PackTier.Extended))
        assertEquals(meiri.size.toLong(), viewModel.bavli().missingBytes(PackTier.Extended))

        // The extended one gets the rest.
        viewModel.downloadPack(CommentaryCorpus.Bavli, PackTier.Extended)
        advanceUntilIdle()
        assertTrue(viewModel.bavli().packInstalled(PackTier.Extended))
        assertEquals(setOf("bavli-ritva.zip", "bavli-ran.zip", "bavli-meiri.zip"), downloader.requested.map { it.substringAfterLast('/') }.toSet())

        viewModel.removePack(CommentaryCorpus.Bavli, PackTier.Extended)
        advanceUntilIdle()
        assertFalse(viewModel.bavli().packInstalled(PackTier.Simple))
        assertEquals(0L, viewModel.uiState.value.usedBytes)
        assertTrue(root.list().isNullOrEmpty())
    }

    @Test
    fun cancellingThePackStopsWhatIsUnderWayAndLeavesNothing() = runTest {
        val viewModel = LearningTextsViewModel(store(FakeDownloader(files)))
        viewModel.downloadPack(CommentaryCorpus.Bavli, PackTier.Simple)
        viewModel.cancelPack(CommentaryCorpus.Bavli, PackTier.Simple)
        advanceUntilIdle()
        assertEquals(listOf(PackState.NotInstalled, PackState.NotInstalled), viewModel.bavli().simple.map { it.state })
        assertTrue(root.list().isNullOrEmpty())
    }

    @Test
    fun noConnectionIsAFailureThatCanBeRetried() = runTest {
        val viewModel = LearningTextsViewModel(store(FakeDownloader(files, fail = true)))
        viewModel.download("bavli-ritva")
        advanceUntilIdle()
        assertEquals(PackState.Failed(PackFailure.Network), viewModel.bavli().stateOf("bavli-ritva"))
        assertTrue(viewModel.bavli().stateOf("bavli-ritva").canDownload)
        assertFalse(File(root, "bavli-ritva").exists())
    }

    @Test
    fun aLostConnectionKeepsWhatArrivedAndTheNextTryGoesOnFromThere() = runTest {
        var offline = true
        val offsets = mutableListOf<Long>()
        // Sends half and drops the line the first time; on the next try, sends the rest after what the file holds.
        val downloader = PackDownloader { _, target, onBytes, _ ->
            offsets += if (target.isFile) target.length() else 0L
            if (offline) {
                target.writeBytes(ritva.copyOf(ritva.size / 2))
                offline = false
                throw IOException("connection lost")
            }
            target.appendBytes(ritva.copyOfRange(target.length().toInt(), ritva.size))
            onBytes(ritva.size.toLong())
        }
        val viewModel = LearningTextsViewModel(store(downloader))
        viewModel.download("bavli-ritva")
        advanceUntilIdle()
        assertEquals(PackState.Failed(PackFailure.Network), viewModel.bavli().stateOf("bavli-ritva"))
        viewModel.download("bavli-ritva")
        advanceUntilIdle()
        assertEquals(PackState.Installed, viewModel.bavli().stateOf("bavli-ritva"))
        assertEquals(listOf(0L, ritva.size / 2L), offsets)
        assertEquals(listOf("bavli-ritva"), root.list()!!.toList())
    }

    @Test
    fun aDamagedFileIsRefused() = runTest {
        val viewModel = LearningTextsViewModel(store(FakeDownloader(mapOf("bavli-ritva.zip" to ran))))
        viewModel.download("bavli-ritva")
        advanceUntilIdle()
        assertEquals(PackState.Failed(PackFailure.Checksum), viewModel.bavli().stateOf("bavli-ritva"))
        assertFalse(File(root, "bavli-ritva").exists())
    }

    @Test
    fun aDownloadThatWouldWriteOutsideItsFolderIsRefused() = runTest {
        val sneaky = zip("bavli-ritva", mapOf("../x.txt" to "x"))
        val sneakyManifest = manifest.copy(packs = manifest.packs.map { if (it.id == "bavli-ritva") it.copy(bytes = sneaky.size.toLong(), sha256 = sha256(sneaky)) else it })
        val store = store(FakeDownloader(mapOf("bavli-ritva.zip" to sneaky)), sneakyManifest)
        store.download("bavli-ritva")
        advanceUntilIdle()
        assertEquals(PackState.Failed(PackFailure.Storage), store.states.value["bavli-ritva"])
        assertFalse(File(root, "bavli-ritva").exists())
        assertFalse(File(root.parentFile, "x.txt").exists())
    }

    @Test
    fun anotherCommentarysFileIsRefusedEvenWhenItsChecksumIsListed() = runTest {
        // The manifest's bytes and digest for Ritva are Ran's file: its pack.txt names another commentary.
        val mixedUp = manifest.copy(packs = manifest.packs.map { if (it.id == "bavli-ritva") it.copy(bytes = ran.size.toLong(), sha256 = sha256(ran)) else it })
        val store = store(FakeDownloader(mapOf("bavli-ritva.zip" to ran)), mixedUp)
        store.download("bavli-ritva")
        advanceUntilIdle()
        assertEquals(PackState.Failed(PackFailure.Storage), store.states.value["bavli-ritva"])
        assertFalse(File(root, "bavli-ritva").exists())
    }

    @Test
    fun removingDeletesTheDownload() = runTest {
        val store = store(FakeDownloader(files))
        val viewModel = LearningTextsViewModel(store)
        viewModel.download("bavli-ritva")
        advanceUntilIdle()
        viewModel.remove("bavli-ritva")
        advanceUntilIdle()
        assertEquals(PackState.NotInstalled, viewModel.bavli().stateOf("bavli-ritva"))
        assertEquals(0L, viewModel.uiState.value.usedBytes)
        assertFalse(File(root, "bavli-ritva").exists())
        assertTrue(store.library.comments("bavli-ritva", ref()).isEmpty())
    }

    @Test
    fun anInstalledDownloadIsSeenAgainAfterARestartAndWhatAnEarlierVersionLeftIsCleared() = runTest {
        store(FakeDownloader(files)).download("bavli-ritva")
        advanceUntilIdle()
        // A download per corpus, as the previous version kept them, and a process death in the middle of unpacking.
        File(root, "bavli").mkdirs()
        File(root, ".partial-mishnah-yachin").mkdirs()
        val again = store(FakeDownloader(files))
        advanceUntilIdle()
        assertEquals(PackState.Installed, again.states.value["bavli-ritva"])
        assertEquals(listOf("bavli-ritva"), root.list()!!.toList())
    }

    @Test
    fun downloadsAskedForTogetherAllArrive() = runTest {
        val downloader = FakeDownloader(files)
        val store = store(downloader)
        val ids = listOf("bavli-ritva", "bavli-ran", "bavli-meiri", "mishnah-yachin")
        ids.forEach(store::download)
        // A few at a time: the rest wait their turn.
        assertTrue(ids.all { store.states.value[it] == PackState.Queued })
        advanceUntilIdle()
        assertTrue(ids.all { store.states.value[it] == PackState.Installed })
        assertEquals(4, downloader.requested.size)
    }

    @Test
    fun aDeveloperInstallsADownloadFromAFileOnlyIfItIsTheManifestsOwn() = runTest {
        val store = store(FakeDownloader(files))
        assertNull(store.installFromStream(zip("other").inputStream()))
        assertEquals("mishnah-yachin", store.installFromStream(yachin.inputStream()))
        assertEquals(PackState.Installed, store.states.value["mishnah-yachin"])
    }

    @Test
    fun aListPutsTheMostLearnedFirstAndTheRestByName() {
        val packs = listOf("bavli-zeta", "bavli-tosafot", "bavli-alpha", "bavli-rashi").map { pack(it, PackTier.Simple) }
        assertEquals(
            listOf("bavli-rashi", "bavli-tosafot", "bavli-alpha", "bavli-zeta"),
            orderedPacks(packs, { it }, { it.id.removePrefix("bavli-") }, java.util.Locale.ENGLISH).map { it.id },
        )
    }
}
