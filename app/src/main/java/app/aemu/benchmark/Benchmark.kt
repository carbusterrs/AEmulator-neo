/* Historical benchmark, 2026-12-23. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.benchmark

import android.content.Context
import android.os.Build
import java.io.File

/**
 * One real, completed boot of a device, as measured by the app itself:
 * [bootMs] is the same interval the library already shows as "last boot"
 * (VM start until the guest reports sys.boot_completed), [screenMs] is when
 * the boot animation ended (service.bootanim.exit), 0 when the firmware
 * never reported it. Nothing here is estimated or invented.
 */
data class BootResult(
    val deviceId: String,
    val deviceName: String,
    val androidRelease: String,
    val api: Int,
    val timestampMs: Long,
    val bootMs: Long,
    val screenMs: Long = 0,
    val hostModel: String = "",
    val firstBoot: Boolean = false,
)

data class DeviceBenchmark(
    val deviceId: String,
    val deviceName: String,
    val androidRelease: String,
    val api: Int,
    val results: List<BootResult>, // newest first
) {
    val bestMs: Long get() = results.minOf { it.bootMs }
    val averageMs: Long get() = results.sumOf { it.bootMs } / results.size
    val lastMs: Long get() = results.first().bootMs
    val count: Int get() = results.size
}

object BenchmarkStats {
    /** Group by device, newest result first inside a group, groups by best time. */
    fun group(results: List<BootResult>): List<DeviceBenchmark> =
        results.groupBy { it.deviceId }.values.map { rs ->
            val sorted = rs.sortedByDescending { it.timestampMs }
            val newest = sorted.first()
            DeviceBenchmark(newest.deviceId, newest.deviceName, newest.androidRelease, newest.api, sorted)
        }.sortedBy { it.bestMs }

    fun withoutDevice(results: List<BootResult>, deviceId: String): List<BootResult> =
        results.filter { it.deviceId != deviceId }
}

/** Line format, tab separated with escaping; no JSON so it stays unit-testable. */
object BenchmarkCodec {
    fun encode(r: BootResult): String = listOf(
        esc(r.deviceId), esc(r.deviceName), esc(r.androidRelease), r.api.toString(),
        r.timestampMs.toString(), r.bootMs.toString(), r.screenMs.toString(),
        esc(r.hostModel), if (r.firstBoot) "1" else "0",
    ).joinToString("\t")

    fun decode(line: String): BootResult? {
        val p = line.split("\t")
        if (p.size < 9) return null
        return runCatching {
            BootResult(
                deviceId = unesc(p[0]), deviceName = unesc(p[1]), androidRelease = unesc(p[2]),
                api = p[3].toInt(), timestampMs = p[4].toLong(), bootMs = p[5].toLong(),
                screenMs = p[6].toLong(), hostModel = unesc(p[7]), firstBoot = p[8] == "1",
            )
        }.getOrNull()?.takeIf { it.bootMs > 0 }
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")
    private fun unesc(s: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) {
                out.append(when (s[i + 1]) { 't' -> '\t'; 'n' -> '\n'; else -> s[i + 1] }); i += 2
            } else { out.append(s[i]); i++ }
        }
        return out.toString()
    }
}

/** Persistent boot history in the app's files dir; survives restarts, append-only. */
object BenchmarkStore {
    private const val FILE = "benchmark-history.tsv"
    private const val MAX_RESULTS = 500

    fun hostModel(): String =
        listOf(Build.MANUFACTURER, Build.MODEL).filter { !it.isNullOrBlank() }
            .joinToString(" ").trim().ifBlank { "Android device" }

    @Synchronized
    fun record(ctx: Context, result: BootResult) {
        if (result.bootMs <= 0) return
        val f = File(ctx.applicationContext.filesDir, FILE)
        val all = (read(ctx) + result).takeLast(MAX_RESULTS)
        val tmp = File(f.parentFile, "$FILE.tmp")
        tmp.writeText(all.joinToString("\n") { BenchmarkCodec.encode(it) } + "\n")
        tmp.renameTo(f)
    }

    @Synchronized
    fun read(ctx: Context): List<BootResult> {
        val f = File(ctx.applicationContext.filesDir, FILE)
        if (!f.isFile) return emptyList()
        return runCatching { f.readLines().mapNotNull { BenchmarkCodec.decode(it) } }.getOrDefault(emptyList())
    }

    @Synchronized
    fun clear(ctx: Context, deviceId: String? = null) {
        val f = File(ctx.applicationContext.filesDir, FILE)
        if (deviceId == null) { f.delete(); return }
        val kept = BenchmarkStats.withoutDevice(read(ctx), deviceId)
        if (kept.isEmpty()) f.delete()
        else f.writeText(kept.joinToString("\n") { BenchmarkCodec.encode(it) } + "\n")
    }
}
