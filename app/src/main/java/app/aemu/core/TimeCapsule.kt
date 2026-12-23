package app.aemu.core

import java.net.URLEncoder

/**
 * Time Capsule: guest HTTP requests are answered from the Wayback Machine
 * snapshot nearest to the date chosen in the device settings.
 *
 * The availability API returns the closest snapshot to the requested
 * timestamp, so an exact-day snapshot is used when it exists and the
 * nearest available one otherwise.
 */
object TimeCapsule {
    const val DEFAULT_DATE = "2011-01-01"
    const val ARCHIVE_HOST = "web.archive.org"

    private val DATE = Regex("""(\d{4})-(\d{2})-(\d{2})""")

    /** "2011-06-15" -> "20110615"; anything unparsable falls back to [DEFAULT_DATE]. */
    fun timestamp(date: String): String {
        val m = DATE.matchEntire(date.trim()) ?: return timestamp(DEFAULT_DATE)
        val (y, mo, d) = m.destructured
        if (mo.toInt() !in 1..12 || d.toInt() !in 1..31) return timestamp(DEFAULT_DATE)
        return y + mo + d
    }

    fun sanitizeDate(date: String): String =
        if (DATE.matchEntire(date.trim()) != null && timestamp(date) != timestamp(DEFAULT_DATE) || date.trim() == DEFAULT_DATE)
            date.trim() else DEFAULT_DATE

    fun isArchiveHost(host: String): Boolean =
        host.substringBefore(':').equals(ARCHIVE_HOST, ignoreCase = true)

    /** Availability API URL asking for the snapshot of [original] closest to [date]. */
    fun availableApiUrl(original: String, date: String): String =
        "https://archive.org/wayback/available?url=" +
            URLEncoder.encode(original, "UTF-8") + "&timestamp=" + timestamp(date)

    /**
     * The closest snapshot URL from an availability-API answer, or null when
     * the page was never archived. The answer looks like
     * {"archived_snapshots":{"closest":{"available":true,"url":"http://web.archive.org/web/201106.../http://example.com/","timestamp":"201106...","status":"200"}}}
     */
    fun closestSnapshotUrl(apiJson: String): String? {
        val url = Regex(""""url"\s*:\s*"([^"]+)"""").find(apiJson)?.groupValues?.get(1) ?: return null
        if (!apiJson.contains("\"available\":true") && !apiJson.contains("\"available\": true")) return null
        return url.replace("\\/", "/")
    }

    /**
     * Turn a snapshot URL into the bare archived page: the if_ flag drops the
     * Wayback toolbar/banner while keeping its link rewriting, so CSS,
     * images and links keep pointing at archived copies.
     */
    fun bareSnapshotUrl(snapshot: String): String {
        val https = snapshot.replaceFirst("http://$ARCHIVE_HOST", "https://$ARCHIVE_HOST")
        return https.replace(Regex("""(/web/\d{4,14})([a-z]{2}_)?/"""), "$1if_/")
    }

    /** Direct Wayback URL for [original] at [date]; Wayback itself redirects to the nearest snapshot. */
    fun archiveUrl(original: String, date: String): String =
        "https://$ARCHIVE_HOST/web/${timestamp(date)}if_/$original"

    /**
     * Where a guest HTTP request should be fetched from: requests already
     * aimed at the archive (rewritten links/resources) go to the archive
     * over HTTPS as-is; everything else goes to its nearest snapshot.
     */
    fun fetchUrl(host: String, path: String, date: String): String =
        if (isArchiveHost(host)) "https://$ARCHIVE_HOST$path"
        else archiveUrl("http://${host.trim()}$path", date)

    /** Keep the guest on plain HTTP so its requests stay interceptable: archived pages link to https://web.archive.org. */
    fun rewriteForGuest(body: String): String =
        body.replace("https://$ARCHIVE_HOST", "http://$ARCHIVE_HOST")
            .replace("//$ARCHIVE_HOST", "http://$ARCHIVE_HOST")
}
