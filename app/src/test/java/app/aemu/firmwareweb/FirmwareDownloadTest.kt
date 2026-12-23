package app.aemu.firmwareweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread
import java.nio.file.Files

class FirmwareDownloadTest {

    @Test fun progressKnownAndUnknownSize() {
        assertEquals(0.5f, FirmwareDownload.progress(50, 100), 0.001f)
        assertEquals(1f, FirmwareDownload.progress(150, 100), 0.001f)
        assertEquals(-1f, FirmwareDownload.progress(50, -1), 0.001f)
        assertEquals(-1f, FirmwareDownload.progress(0, 0), 0.001f)
    }

    @Test fun fileNameFromContentDisposition() {
        assertEquals(
            "SM-G930F_XXU.zip",
            FirmwareDownload.fileName(
                "https://example.com/dl?id=7",
                "attachment; filename=\"SM-G930F_XXU.zip\"",
                null, "application/zip",
            ),
        )
        assertEquals(
            "firmware ą.zip",
            FirmwareDownload.fileName(
                "https://example.com/dl",
                "attachment; filename*=UTF-8''firmware%20%C4%85.zip",
                null, null,
            ),
        )
    }

    @Test fun fileNameFallsBackToSuggestionThenUrl() {
        assertEquals("suggested.tar.md5",
            FirmwareDownload.fileName("https://example.com/x", null, "suggested.tar.md5", null))
        assertEquals("rom.zip",
            FirmwareDownload.fileName("https://example.com/files/rom.zip?token=abc", null, null, null))
        // no extension anywhere: guessed from the MIME type
        assertEquals("download.zip",
            FirmwareDownload.fileName("https://example.com/download", null, null, "application/zip"))
        // path traversal in a hostile header is stripped to a bare name
        assertEquals("evil.zip",
            FirmwareDownload.fileName("https://example.com/x", "attachment; filename=\"../../evil.zip\"", null, null))
    }

    /** Tiny one-shot HTTP server: [handler] gets the request path, returns raw response bytes. */
    private class MiniServer(val handler: (String, Map<String, String>) -> ByteArray) {
        private val socket = ServerSocket(0)
        val base = "http://127.0.0.1:${socket.localPort}"
        @Volatile var running = true
        private val worker = thread(isDaemon = true) {
            while (running) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    runCatching {
                        client.use { c ->
                            val reader = c.getInputStream().bufferedReader()
                            val requestLine = reader.readLine() ?: return@use
                            val headers = mutableMapOf<String, String>()
                            while (true) {
                                val line = reader.readLine()
                                if (line.isNullOrEmpty()) break
                                val i = line.indexOf(':')
                                if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
                            }
                            val path = requestLine.split(' ').getOrNull(1) ?: "/"
                            c.getOutputStream().apply { write(handler(path, headers)); flush() }
                        }
                    }
                }
            }
        }
        fun stop() { running = false; runCatching { socket.close() } }
    }

    private fun response(status: String, headers: Map<String, String>, body: ByteArray): ByteArray {
        val head = buildString {
            append("HTTP/1.1 $status\r\n")
            headers.forEach { (k, v) -> append("$k: $v\r\n") }
            append("Connection: close\r\n\r\n")
        }
        return head.toByteArray() + body
    }

    @Test fun downloadsThroughRedirectWithCookiesAndProgress() {
        val payload = ByteArray(200_000) { (it % 251).toByte() }
        var seenCookie: String? = null
        var seenReferer: String? = null
        val srv = MiniServer { path, headers ->
            if (path == "/start") response("302 Found", mapOf("Location" to "/file.zip"), ByteArray(0))
            else {
                seenCookie = headers["cookie"]
                seenReferer = headers["referer"]
                response("200 OK", mapOf(
                    "Content-Type" to "application/zip",
                    "Content-Disposition" to "attachment; filename=\"fw.zip\"",
                    "Content-Length" to payload.size.toString(),
                ), payload)
            }
        }
        val base = srv.base
        try {
            val dir = Files.createTempDirectory("fw-dl").toFile()
            val progress = mutableListOf<Pair<Long, Long>>()
            val file = FirmwareDownload.download(
                FirmwareDownloadRequest("$base/start", cookie = "session=abc", referer = "$base/page", userAgent = "TestUA"),
                dir, { false },
            ) { d, t -> progress += d to t }
            assertEquals("fw.zip", file.name)
            assertEquals(payload.size.toLong(), file.length())
            assertEquals("session=abc", seenCookie)
            assertEquals("$base/page", seenReferer)
            assertEquals(payload.size.toLong(), progress.last().first)
            assertEquals(payload.size.toLong(), progress.last().second)
            assertFalse(File(dir, "fw.zip.part").exists())
        } finally { srv.stop() }
    }

    @Test fun unknownSizeReportsIndeterminateProgress() {
        val payload = ByteArray(50_000) { 7 }
        // no Content-Length header: size unknown to the downloader
        val srv = MiniServer { _, _ ->
            response("200 OK", mapOf("Content-Type" to "application/octet-stream"), payload)
        }
        val base = srv.base
        try {
            val dir = Files.createTempDirectory("fw-dl").toFile()
            val totals = mutableListOf<Long>()
            val file = FirmwareDownload.download(
                FirmwareDownloadRequest("$base/fw.bin"), dir, { false },
            ) { _, t -> totals += t }
            assertEquals(payload.size.toLong(), file.length())
            assertTrue(totals.all { it == -1L })
            assertEquals(-1f, FirmwareDownload.progress(10, totals.last()), 0.001f)
        } finally { srv.stop() }
    }

    @Test fun cancellationLeavesNoPartialFile() {
        val payload = ByteArray(2_000_000) { 3 }
        val srv = MiniServer { _, _ ->
            response("200 OK", mapOf(
                "Content-Type" to "application/zip",
                "Content-Length" to payload.size.toString(),
            ), payload)
        }
        val base = srv.base
        try {
            val dir = Files.createTempDirectory("fw-dl").toFile()
            var calls = 0
            try {
                FirmwareDownload.download(FirmwareDownloadRequest("$base/fw.zip"), dir, { ++calls > 3 }) { _, _ -> }
                fail("expected cancellation")
            } catch (e: DownloadCancelledException) {
                // expected
            }
            assertTrue(dir.listFiles().isNullOrEmpty())
        } finally { srv.stop() }
    }

    @Test fun htmlLoginPageIsAnErrorNotAFirmware() {
        val srv = MiniServer { _, _ ->
            val body = "<html>sign in</html>".toByteArray()
            response("200 OK", mapOf(
                "Content-Type" to "text/html; charset=utf-8",
                "Content-Length" to body.size.toString(),
            ), body)
        }
        val base = srv.base
        try {
            val dir = Files.createTempDirectory("fw-dl").toFile()
            try {
                FirmwareDownload.download(FirmwareDownloadRequest("$base/fw.zip"), dir, { false }) { _, _ -> }
                fail("expected HTML rejection")
            } catch (e: java.io.IOException) {
                assertTrue(e.message!!.contains("web page"))
            }
            assertTrue(dir.listFiles().isNullOrEmpty())
        } finally { srv.stop() }
    }
}
