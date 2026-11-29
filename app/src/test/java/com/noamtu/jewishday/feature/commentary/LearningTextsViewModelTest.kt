// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.core.reader.CommentaryManifest
import com.noamtu.jewishday.core.reader.CommentaryPack
import com.noamtu.jewishday.core.reader.CommentaryRef
import com.noamtu.jewishday.testing.MainDispatcherRule
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Settings' list of commentary packs through every state of a download, with a downloader that stays on the phone. */
@OptIn(ExperimentalCoroutinesApi::class)
class LearningTextsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val root = createTempDirectory("packs").toFile()

    @After
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun zip(id: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            mapOf(
                "pack.txt" to "$id\n",
                "Berakhot.txt" to "<b>מאימתי</b> קורין.\nמשעה שהכהנים.\n",
                "Berakhot.idx" to "2a:1\t0\t2\n",
            ).forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private val rashi = zip("bavli-rashi")

    private fun pack(id: String, bytes: ByteArray) = CommentaryPack(
        id = id, corpus = CommentaryCorpus.Bavli, nameEn = id, nameHe = id, licence = "Public domain", licenceUrl = "",
        nonCommercial = false, file = "$id.zip", bytes = bytes.size.toLong(), unpackedBytes = 0, sha256 = sha256(bytes), books = 1, credit = "", creditHe = "",
    )

    private val tosafot = zip("bavli-tosafot")
    private val ran = zip("bavli-ran")
    private val mishnah = zip("mishnah-bartenura")

    private val manifest = CommentaryManifest("https://example.org/texts-1/", listOf(pack("bavli-rashi", rashi)))

    private val several = CommentaryManifest(
        "https://example.org/texts-1/",
        listOf(pack("bavli-rashi", rashi), pack("bavli-tosafot", tosafot), pack("bavli-ran", ran), pack("mishnah-bartenura", mishnah).copy(corpus = CommentaryCorpus.Mishnah)),
    )

    /** Serves [bytes] for every URL, a chunk at a time, after [gate] opens; records what was asked for. */
    private class FakeDownloader(private val bytes: () -> ByteArray, private val fail: Boolean = false) : PackDownloader {
        val gate = CountDownLatch(0)
        val requested = mutableListOf<String>()

        override fun download(url: String, target: File, onBytes: (Long) -> Unit, stillWanted: () -> Boolean) {
            requested += url
            if (fail) throw IOException("offline")
            gate.await()
            val data = bytes()
            onBytes(data.size / 2L)
            if (!stillWanted()) throw kotlinx.coroutines.CancellationException("cancelled")
            target.writeBytes(data)
            onBytes(data.size.toLong())
        }
    }

    private fun TestScope.store(downloader: PackDownloader, manifest: CommentaryManifest = this@LearningTextsViewModelTest.manifest) = CommentaryPackStore(
        manifest = manifest,
        root = root,
        downloader = downloader,
        scope = this,
        io = StandardTestDispatcher(testScheduler),
        baseUrl = { manifest.baseUrl },
    )

    @Test
    fun aDownloadIsVerifiedUnpackedAndRead() = runTest {
        val downloader = FakeDownloader({ rashi })
        val store = store(downloader)
        val viewModel = LearningTextsViewModel(store)
        assertEquals(PackState.NotInstalled, viewModel.uiState.value.rows.single().state)

        viewModel.download("bavli-rashi")
        // Asked for, it waits its turn (none is ahead of it here).
        assertEquals(PackState.Queued, viewModel.uiState.value.rows.single().state)
        advanceUntilIdle()

        assertEquals(PackState.Installed, viewModel.uiState.value.rows.single().state)
        assertEquals(listOf("https://example.org/texts-1/bavli-rashi.zip"), downloader.requested)
        assertTrue(viewModel.uiState.value.usedBytes > 0)
        assertEquals(
            listOf("<b>מאימתי</b> קורין.", "משעה שהכהנים."),
            store.library.comments("bavli-rashi", CommentaryRef(CommentaryCorpus.Bavli, "Berakhot", "2a:1")),
        )
        // Nothing half-done is left beside it.
        assertEquals(listOf("bavli-rashi"), root.list()!!.toList())
    }

    @Test
    fun noConnectionIsAFailureThatCanBeRetried() = runTest {
        val store = store(FakeDownloader({ rashi }, fail = true))
        val viewModel = LearningTextsViewModel(store)
        viewModel.download("bavli-rashi")
        advanceUntilIdle()
        assertEquals(PackState.Failed(PackFailure.Network), viewModel.uiState.value.rows.single().state)
        assertFalse(File(root, "bavli-rashi").exists())
    }

    @Test
    fun aLostConnectionKeepsWhatArrivedAndTheNextTryGoesOnFromThere() = runTest {
        var offline = true
        val offsets = mutableListOf<Long>()
        // Sends half and drops the line the first time; on the next try, sends the rest after what the file holds.
        val downloader = PackDownloader { _, target, onBytes, _ ->
            offsets += if (target.isFile) target.length() else 0L
            if (offline) {
                target.writeBytes(rashi.copyOf(rashi.size / 2))
                offline = false
                throw IOException("connection lost")
            }
            target.appendBytes(rashi.copyOfRange(target.length().toInt(), rashi.size))
            onBytes(rashi.size.toLong())
        }
        val viewModel = LearningTextsViewModel(store(downloader))
        viewModel.download("bavli-rashi")
        advanceUntilIdle()
        assertEquals(PackState.Failed(PackFailure.Network), viewModel.uiState.value.rows.single().state)
        viewModel.download("bavli-rashi")
        advanceUntilIdle()
        assertEquals(PackState.Installed, viewModel.uiState.value.rows.single().state)
        assertEquals(listOf(0L, rashi.size / 2L), offsets)
        assertEquals(listOf("bavli-rashi"), root.list()!!.toList())
    }

    @Test
    fun aDamagedFileIsRefused() = runTest {
        val viewModel = LearningTextsViewModel(store(FakeDownloader({ zip("bavli-tosafot") })))
        viewModel.download("bavli-rashi")
        advanceUntilIdle()
        assertEquals(PackState.Failed(PackFailure.Checksum), viewModel.uiState.value.rows.single().state)
        assertFalse(File(root, "bavli-rashi").exists())
    }

    @Test
    fun cancellingStopsTheDownloadAndLeavesNothing() = runTest {
        val viewModel = LearningTextsViewModel(store(FakeDownloader({ rashi })))
        viewModel.download("bavli-rashi")
        viewModel.cancel("bavli-rashi")
        advanceUntilIdle()
        assertEquals(PackState.NotInstalled, viewModel.uiState.value.rows.single().state)
        assertTrue(root.list().isNullOrEmpty())
    }

    @Test
    fun removingDeletesThePack() = runTest {
        val viewModel = LearningTextsViewModel(store(FakeDownloader({ rashi })))
        viewModel.download("bavli-rashi")
        advanceUntilIdle()
        viewModel.remove("bavli-rashi")
        advanceUntilIdle()
        assertEquals(PackState.NotInstalled, viewModel.uiState.value.rows.single().state)
        assertEquals(0L, viewModel.uiState.value.usedBytes)
        assertFalse(File(root, "bavli-rashi").exists())
    }

    @Test
    fun anInstalledPackIsSeenAgainAfterARestartAndHalfDoneWorkIsCleared() = runTest {
        store(FakeDownloader({ rashi })).download("bavli-rashi")
        advanceUntilIdle()
        // What a process death in the middle of another download leaves behind.
        File(root, ".partial-bavli-tosafot.zip").writeText("half")
        val again = store(FakeDownloader({ rashi }))
        advanceUntilIdle()
        assertEquals(PackState.Installed, again.states.value["bavli-rashi"])
        assertEquals(listOf("bavli-rashi"), root.list()!!.toList())
    }

    @Test
    fun aDeveloperInstallsAPackFromAFileOnlyIfItIsTheManifestsOwn() = runTest {
        val store = store(FakeDownloader({ rashi }))
        assertEquals(null, store.installFromStream(zip("something-else").inputStream()))
        assertEquals("bavli-rashi", store.installFromStream(rashi.inputStream()))
        assertEquals(PackState.Installed, store.states.value["bavli-rashi"])
    }

    @Test
    fun downloadingAGroupQueuesEachOfItsPacksAndGetsThemAll() = runTest {
        val bytes = mapOf("bavli-rashi" to rashi, "bavli-tosafot" to tosafot, "bavli-ran" to ran, "mishnah-bartenura" to mishnah)
        val requested = mutableListOf<String>()
        val downloader = PackDownloader { url, target, onBytes, _ ->
            val id = url.substringAfterLast('/').removeSuffix(".zip")
            requested += id
            target.writeBytes(bytes.getValue(id))
            onBytes(target.length())
        }
        val viewModel = LearningTextsViewModel(store(downloader, several))
        viewModel.downloadAll(CommentaryCorpus.Bavli)
        // All three wait their turn; the Mishnah's pack is not asked for.
        assertEquals(
            listOf(PackState.Queued, PackState.Queued, PackState.Queued, PackState.NotInstalled),
            viewModel.uiState.value.rows.map { it.state },
        )
        advanceUntilIdle()
        assertEquals(setOf("bavli-rashi", "bavli-tosafot", "bavli-ran"), requested.toSet())
        assertEquals(
            listOf(PackState.Installed, PackState.Installed, PackState.Installed, PackState.NotInstalled),
            viewModel.uiState.value.rows.map { it.state },
        )
    }

    @Test
    fun cancellingAGroupStopsWhatIsWaitingAndLeavesNothing() = runTest {
        val viewModel = LearningTextsViewModel(store(FakeDownloader({ rashi }), several))
        viewModel.downloadAll(CommentaryCorpus.Bavli)
        viewModel.cancelAll(CommentaryCorpus.Bavli)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.rows.all { it.state == PackState.NotInstalled })
        assertTrue(root.list().isNullOrEmpty())
    }

    @Test
    fun aListPutsTheMostLearnedFirstAndTheRestByName() {
        val names = listOf("bavli-zeta", "bavli-tosafot", "bavli-alpha", "bavli-rashi")
        val packs = names.map { pack(it, rashi) }
        assertEquals(
            listOf("bavli-rashi", "bavli-tosafot", "bavli-alpha", "bavli-zeta"),
            orderedPacks(packs, { it }, { it.id.removePrefix("bavli-") }, java.util.Locale.ENGLISH).map { it.id },
        )
    }
}
