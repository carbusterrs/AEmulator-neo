/* Firmware download from the in-app WebView services, 2026-12-23. GPL-3.0; see NOTICE.md. */
package app.aemu.firmwareweb

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/** What the WebView handed us when a service started a download. */
data class FirmwareDownloadRequest(
    val url: String,
    val suggestedName: String? = null,
    val mimeType: String? = null,
    val contentLength: Long = -1L,
    val userAgent: String? = null,
    val cookie: String? = null,
    val referer: String? = null,
)

class DownloadCancelledException : IOException("cancelled")

/**
 * Pure helpers + the actual transfer for firmware files started in the services WebView.
 * Kept free of Android APIs so the naming/progress/cancel logic is unit-testable.
 */
object FirmwareDownload {

    /** Progress fraction in 0..1, or -1 when the server did not tell us the size. */
    fun progress(downloaded: Long, total: Long): Float =
        if (total > 0) (downloaded.toDouble() / total).coerceIn(0.0, 1.0).toFloat() else -1f

    /**
     * The file name to save under: Content-Disposition wins, then the WebView's suggestion,
     * then the last URL path segment. Always a bare, filesystem-safe name with an extension
     * guessed from the MIME type when the name has none.
     */
    fun fileName(
        url: String,
        contentDisposition: String?,
        suggestedName: String?,
        mimeType: String?,
    ): String {
        val fromHeader = contentDisposition?.let { cd ->
            Regex("""filename\*\s*=\s*[^']*'[^']*'([^;]+)""", RegexOption.IGNORE_CASE).find(cd)?.groupValues?.get(1)
                ?: Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE).find(cd)?.groupValues?.get(1)
        }?.let { runCatching { URLDecoder.decode(it.trim(), "UTF-8") }.getOrNull() }
        val fromUrl = runCatching {
            URL(url).path.substringAfterLast('/').takeIf { it.isNotBlank() }
                ?.let { URLDecoder.decode(it, "UTF-8") }
        }.getOrNull()
        var name = listOf(fromHeader, suggestedName, fromUrl)
            .firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
        // bare name only: no directories, no characters filesystems dislike
        name = name.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_")
            .trim().trim('.')
        if (name.isBlank()) name = "firmware"
        if (!name.contains('.')) name += extensionFor(mimeType)
        return name
    }

    private fun extensionFor(mimeType: String?): String = when (mimeType?.substringBefore(';')?.trim()?.lowercase()) {
        "application/zip", "application/x-zip-compressed" -> ".zip"
        "application/x-tar" -> ".tar"
        "application/gzip", "application/x-gzip" -> ".gz"
        "application/x-7z-compressed" -> ".7z"
        "application/vnd.rar", "application/x-rar-compressed" -> ".rar"
        else -> ".bin"
    }

    /**
     * Downloads [request] into [dir] (created if needed), reporting (downloaded, total) as it
     * goes; total is -1 when unknown. Follows redirects manually so the WebView session's
     * cookies/User-Agent/Referer ride along. [isCancelled] is polled between chunks; a
     * cancelled or failed transfer leaves no partial file behind. Returns the finished file.
     *
     * This deliberately does not try to bypass logins, CAPTCHA or any other access control:
     * whatever the service serves to the signed-in WebView session is what gets downloaded,
     * and an HTML login page comes back as an error instead of a "firmware".
     */
    fun download(
        request: FirmwareDownloadRequest,
        dir: File,
        isCancelled: () -> Boolean,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): File {
        dir.mkdirs()
        var url = request.url
        var connection: HttpURLConnection? = null
        var part: File? = null
        try {
            repeat(11) { hop ->
                if (isCancelled()) throw DownloadCancelledException()
                val conn = URL(url).openConnection() as? HttpURLConnection
                    ?: throw IOException("Unsupported download URL: $url")
                connection = conn
                conn.connectTimeout = 30_000
                conn.readTimeout = 60_000
                conn.instanceFollowRedirects = false
                request.userAgent?.let { conn.setRequestProperty("User-Agent", it) }
                request.cookie?.takeIf { it.isNotBlank() }?.let { conn.setRequestProperty("Cookie", it) }
                request.referer?.takeIf { it.isNotBlank() }?.let { conn.setRequestProperty("Referer", it) }
                conn.setRequestProperty("Accept", "*/*")
                val code = conn.responseCode
                if (code in intArrayOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IOException("Redirect without a location (HTTP $code)")
                    if (hop >= 10) throw IOException("Too many redirects")
                    url = URL(URL(url), location).toExternalForm()
                    conn.disconnect()
                    connection = null
                    return@repeat
                }
                if (code !in 200..299) throw IOException("HTTP $code")
                val type = conn.contentType?.substringBefore(';')?.trim()?.lowercase()
                if (type == "text/html") {
                    // Almost always a login/CAPTCHA wall or an expired link, not a firmware.
                    throw IOException("The service returned a web page instead of a file (sign-in or check may be required)")
                }
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: request.contentLength
                val name = fileName(url, conn.getHeaderField("Content-Disposition"), request.suggestedName, conn.contentType ?: request.mimeType)
                val target = File(dir, name)
                val tmp = File(dir, "$name.part")
                part = tmp
                var downloaded = 0L
                onProgress(0L, total)
                conn.inputStream.use { input ->
                    FileOutputStream(tmp).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (isCancelled()) throw DownloadCancelledException()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            downloaded += n
                            onProgress(downloaded, total)
                        }
                    }
                }
                if (total > 0 && downloaded < total) {
                    throw IOException("Download interrupted: got $downloaded of $total bytes")
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                part = null
                return target
            }
            throw IOException("Too many redirects")
        } catch (t: Throwable) {
            part?.delete()
            throw t
        } finally {
            connection?.disconnect()
        }
    }
}
