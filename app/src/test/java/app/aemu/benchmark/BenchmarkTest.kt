package app.aemu.benchmark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkTest {
    private fun r(id: String, name: String, ts: Long, boot: Long) =
        BootResult(id, name, "4.1.2", 16, ts, boot, screenMs = boot / 2, hostModel = "Host X", firstBoot = ts == 1L)

    @Test fun codecRoundTrip() {
        val orig = r("a\t1", "Galaxy\nS3 \\ test", 1234, 45_000)
        assertEquals(orig, BenchmarkCodec.decode(BenchmarkCodec.encode(orig)))
    }

    @Test fun codecRejectsGarbage() {
        assertNull(BenchmarkCodec.decode(""))
        assertNull(BenchmarkCodec.decode("only\tthree\tfields"))
        assertNull(BenchmarkCodec.decode(BenchmarkCodec.encode(r("a", "A", 1, 0))))
    }

    @Test fun groupingAndStats() {
        val groups = BenchmarkStats.group(listOf(
            r("s3", "Galaxy S3", 1, 60_000),
            r("s3", "Galaxy S3", 3, 40_000),
            r("s3", "Galaxy S3", 2, 50_000),
            r("x10", "Xperia X10", 1, 90_000),
        ))
        assertEquals(2, groups.size)
        val s3 = groups.first() // best time first
        assertEquals("s3", s3.deviceId)
        assertEquals(40_000L, s3.bestMs)
        assertEquals(50_000L, s3.averageMs)
        assertEquals(40_000L, s3.lastMs) // newest timestamp
        assertEquals(3, s3.count)
        assertTrue(s3.results.zipWithNext().all { (a, b) -> a.timestampMs > b.timestampMs })
    }

    @Test fun deletePerDevice() {
        val all = listOf(r("s3", "S3", 1, 10), r("x10", "X10", 1, 20))
        assertEquals(listOf("x10"), BenchmarkStats.withoutDevice(all, "s3").map { it.deviceId })
        assertTrue(BenchmarkStats.withoutDevice(all, "nope").size == 2)
    }
}
