package app.aemu.core

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Host-side HTTP proxy for the Time Capsule. The translator redirects the
 * guest's port-80 connections here (GUEST_HTTP80); each request is answered
 * with the Wayback Machine snapshot nearest to [date], fetched by the host
 * over modern HTTPS. Guest HTTPS (port 443) is not intercepted: that would
 * need a MITM certificate inside the guest, which we do not install.
 */
class TimeCapsuleProxy(private val date: String, private val log: (String) -> Unit) {
    @Volatile private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "time-capsule").apply { isDaemon = true } }
    /** original URL -> nearest snapshot URL ("" = never archived) */
    private val snapshots = ConcurrentHashMap<String, String>()

    fun start(): Int {
        val s = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        server = s
        pool.execute {
            while (!s.isClosed) {
                val client = runCatching { s.accept() }.getOrNull() ?: break
                pool.execute { runCatching { serve(client) }.onFailure { log("time capsule: ${it.message}") } }
            }
        }
        log("time capsule: serving $date snapshots on 127.0.0.1:${s.localPort}")
        return s.localPort
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
        pool.shutdownNow()
    }

    private fun serve(client: Socket) {
        client.use { sock ->
            sock.soTimeout = 30_000
            val input = BufferedInputStream(sock.getInputStream())
            val out = BufferedOutputStream(sock.getOutputStream())
            val head = readHead(input) ?: return
            val lines = head.split("\r\n")
            val parts = lines.firstOrNull()?.split(' ') ?: return
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            var target = parts[1]
            val headers = lines.drop(1).mapNotNull {
                val i = it.indexOf(':')
                if (i <= 0) null else it.substring(0, i).trim().lowercase() to it.substring(i + 1).trim()
            }.toMap()
            // drain a request body, if any, so the connection stays well-formed
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            if (length > 0) input.readNBytesCompat(length.coerceAtMost(1_000_000))

            val host: String
            val path: String
            if (target.startsWith("http://", ignoreCase = true)) {
                val u = URL(target)
                host = u.host + if (u.port > 0) ":${u.port}" else ""
                path = (u.path.ifEmpty { "/" }) + (u.query?.let { "?$it" } ?: "")
            } else {
                host = headers["host"] ?: return
                path = target.ifEmpty { "/" }
            }

            if (method != "GET" && method != "HEAD") {
                return respond(out, 501, "text/html; charset=utf-8",
                    page("Time Capsule", "Only reading (GET) is archived; $method requests are not sent to the live internet."))
            }

            val fetch = resolve(host, path)
            if (fetch == null) {
                return respond(out, 404, "text/html; charset=utf-8",
                    page("Not in the archive", "No snapshot of http://$host$path exists near $date."))
            }
            runCatching { fetchAndRelay(fetch, method, headers, out) }
                .onFailure {
                    log("time capsule: $host$path failed: ${it.message}")
                    runCatching {
                        respond(out, 502, "text/html; charset=utf-8",
                            page("Time Capsule", "The archive could not be reached. Check the phone's internet connection."))
                    }
                }
        }
    }

    /** Archive URL for this request, or null when the page was never archived. */
    private fun resolve(host: String, path: String): String? {
        if (TimeCapsule.isArchiveHost(host)) return TimeCapsule.fetchUrl(host, path, date)
        val original = "http://${host.trim()}$path"
        val cached = snapshots[original]
        if (cached != null) return cached.ifEmpty { null }
        val snapshot = runCatching {
            val conn = URL(TimeCapsule.availableApiUrl(original, date)).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", "AEmulator-Neo TimeCapsule")
            val json = conn.inputStream.bufferedReader().use { it.readText() }
            TimeCapsule.closestSnapshotUrl(json)?.let { TimeCapsule.bareSnapshotUrl(it) }
        }.getOrElse {
            // availability check failed (offline?): let Wayback's own redirect pick the nearest snapshot
            log("time capsule: availability check failed for $original: ${it.message}")
            return TimeCapsule.archiveUrl(original, date)
        }
        snapshots[original] = snapshot ?: ""
        return snapshot
    }

    private fun fetchAndRelay(url: String, method: String, guestHeaders: Map<String, String>, out: BufferedOutputStream) {
        var current = url
        repeat(6) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.requestMethod = method
            guestHeaders["user-agent"]?.let { conn.setRequestProperty("User-Agent", it) }
            guestHeaders["accept"]?.let { conn.setRequestProperty("Accept", it) }
            guestHeaders["accept-language"]?.let { conn.setRequestProperty("Accept-Language", it) }
            // guest cookies/credentials are never forwarded to the archive
            val code = conn.responseCode
            val location = conn.getHeaderField("Location")
            if (code in 300..399 && location != null) {
                current = URL(URL(current), location).toString()
                conn.disconnect()
                return@repeat
            }
            val type = conn.contentType ?: "application/octet-stream"
            val raw = (if (code >= 400) conn.errorStream else conn.inputStream)?.readBytes() ?: ByteArray(0)
            val body = if (type.startsWith("text/") || type.contains("javascript") || type.contains("json")) {
                val charset = Regex("charset=([\\w-]+)").find(type)?.groupValues?.get(1) ?: "UTF-8"
                runCatching {
                    TimeCapsule.rewriteForGuest(String(raw, charset(charset))).toByteArray(charset(charset))
                }.getOrDefault(raw)
            } else raw
            respond(out, code, type, body, headOnly = method == "HEAD")
            return
        }
        respond(out, 502, "text/html; charset=utf-8", page("Time Capsule", "Too many redirects in the archive."))
    }

    private fun respond(out: BufferedOutputStream, code: Int, type: String, body: ByteArray, headOnly: Boolean = false) {
        val reason = when (code) {
            200 -> "OK"; 301 -> "Moved Permanently"; 302 -> "Found"; 304 -> "Not Modified"
            404 -> "Not Found"; 501 -> "Not Implemented"; 502 -> "Bad Gateway"; else -> "Archive"
        }
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            "Connection: close\r\nCache-Control: no-store\r\n\r\n"
        out.write(head.toByteArray(Charsets.US_ASCII))
        if (!headOnly) out.write(body)
        out.flush()
    }

    private fun respond(out: BufferedOutputStream, code: Int, type: String, html: String) =
        respond(out, code, type, html.toByteArray(Charsets.UTF_8))

    private fun page(title: String, text: String) =
        "<html><head><title>$title</title></head><body><h1>$title</h1><p>$text</p>" +
            "<p>Snapshot date: $date (nearest available). Turn the Time Capsule off in the device settings for the live internet.</p></body></html>"

    private fun readHead(input: BufferedInputStream): String? {
        val buf = ByteArrayOutputStream()
        var matched = 0
        while (buf.size() < 64 * 1024) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString("ISO-8859-1")
            buf.write(b)
            matched = when {
                matched == 0 && b == '\r'.code -> 1
                matched == 1 && b == '\n'.code -> 2
                matched == 2 && b == '\r'.code -> 3
                matched == 3 && b == '\n'.code -> return buf.toString("ISO-8859-1")
                else -> if (b == '\r'.code) 1 else 0
            }
        }
        return buf.toString("ISO-8859-1")
    }

    private fun BufferedInputStream.readNBytesCompat(n: Int) {
        var left = n
        val chunk = ByteArray(8192)
        while (left > 0) {
            val read = read(chunk, 0, minOf(left, chunk.size))
            if (read < 0) return
            left -= read
        }
    }
}
