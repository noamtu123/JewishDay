// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import kotlin.io.path.createTempDirectory
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** The real downloader, against a server on this machine: it resumes where it can and starts over where it cannot. */
class HttpPackDownloaderTest {
    private val body = ByteArray(300_000) { (it % 251).toByte() }
    private val dir = createTempDirectory("download").toFile()
    private val ranges = mutableListOf<String?>()
    private var server: HttpServer? = null

    @After
    fun stop() {
        server?.stop(0)
        dir.deleteRecursively()
    }

    /** Serves [body] at /pack.zip, honouring "Range: bytes=N-" only when [ranged]; /old.zip redirects to it. */
    private fun serve(ranged: Boolean): String {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/pack.zip") { exchange ->
            val range = exchange.requestHeaders.getFirst("Range")
            ranges += range
            val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toIntOrNull()
            if (ranged && from != null && from >= body.size) {
                exchange.sendResponseHeaders(416, -1)
            } else if (ranged && from != null) {
                exchange.responseHeaders.add("Content-Range", "bytes $from-${body.size - 1}/${body.size}")
                exchange.sendResponseHeaders(206, (body.size - from).toLong())
                exchange.responseBody.use { it.write(body, from, body.size - from) }
            } else {
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
        }
        http.createContext("/old.zip") { exchange ->
            exchange.responseHeaders.add("Location", "/pack.zip")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        http.start()
        server = http
        return "http://127.0.0.1:${http.address.port}"
    }

    private fun partial(bytes: Int) = File(dir, "partial.zip").apply { writeBytes(body.copyOf(bytes)) }

    @Test
    fun aFreshDownloadFollowsTheRedirectAndGetsTheWholeFile() {
        val url = serve(ranged = true)
        val target = File(dir, "fresh.zip")
        var reported = 0L
        HttpPackDownloader().download("$url/old.zip", target, { reported = it }) { true }
        assertArrayEquals(body, target.readBytes())
        assertEquals(body.size.toLong(), reported)
        assertEquals(listOf<String?>(null), ranges)
    }

    @Test
    fun aDownloadCutShortGoesOnFromWhereItStopped() {
        val url = serve(ranged = true)
        val target = partial(120_000)
        HttpPackDownloader().download("$url/pack.zip", target, {}) { true }
        assertArrayEquals(body, target.readBytes())
        assertEquals(listOf<String?>("bytes=120000-"), ranges)
    }

    @Test
    fun aServerWithoutRangesSendsTheWholeFileAndItIsWrittenAfresh() {
        val url = serve(ranged = false)
        val target = partial(120_000)
        HttpPackDownloader().download("$url/pack.zip", target, {}) { true }
        assertArrayEquals(body, target.readBytes())
    }

    @Test
    fun aFileAlreadyWhollyThereIsLeftAsItIs() {
        val url = serve(ranged = true)
        val target = partial(body.size)
        HttpPackDownloader().download("$url/pack.zip", target, {}) { true }
        assertArrayEquals(body, target.readBytes())
    }
}
