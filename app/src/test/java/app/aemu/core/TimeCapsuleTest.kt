package app.aemu.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeCapsuleTest {
    @Test fun timestampFromDate() {
        assertEquals("20110615", TimeCapsule.timestamp("2011-06-15"))
        assertEquals("20110101", TimeCapsule.timestamp("garbage"))
        assertEquals("20110101", TimeCapsule.timestamp("2011-13-40"))
    }

    @Test fun sanitizeDate() {
        assertEquals("2005-03-02", TimeCapsule.sanitizeDate("2005-03-02"))
        assertEquals(TimeCapsule.DEFAULT_DATE, TimeCapsule.sanitizeDate(""))
        assertEquals(TimeCapsule.DEFAULT_DATE, TimeCapsule.sanitizeDate("15.06.2011"))
    }

    @Test fun archiveUrlUsesChosenDate() {
        assertEquals(
            "https://web.archive.org/web/20110615if_/http://example.com/page?x=1",
            TimeCapsule.archiveUrl("http://example.com/page?x=1", "2011-06-15"),
        )
    }

    @Test fun availableApiAsksForNearest() {
        val url = TimeCapsule.availableApiUrl("http://example.com/", "2011-06-15")
        assertTrue(url.startsWith("https://archive.org/wayback/available?url="))
        assertTrue(url.contains("timestamp=20110615"))
    }

    @Test fun closestSnapshotParsed() {
        val json = """{"archived_snapshots":{"closest":{"available":true,"url":"http://web.archive.org/web/20110614093210/http://example.com/","timestamp":"20110614093210","status":"200"}}}"""
        assertEquals(
            "http://web.archive.org/web/20110614093210/http://example.com/",
            TimeCapsule.closestSnapshotUrl(json),
        )
    }

    @Test fun noSnapshotIsNull() {
        assertNull(TimeCapsule.closestSnapshotUrl("""{"archived_snapshots":{}}"""))
        assertNull(TimeCapsule.closestSnapshotUrl(""))
    }

    @Test fun bareSnapshotDropsToolbar() {
        assertEquals(
            "https://web.archive.org/web/20110614093210if_/http://example.com/",
            TimeCapsule.bareSnapshotUrl("http://web.archive.org/web/20110614093210/http://example.com/"),
        )
    }

    @Test fun archiveRequestsPassThrough() {
        assertTrue(TimeCapsule.isArchiveHost("web.archive.org"))
        assertFalse(TimeCapsule.isArchiveHost("example.com"))
        assertEquals(
            "https://web.archive.org/web/2011if_/http://example.com/a.css",
            TimeCapsule.fetchUrl("web.archive.org", "/web/2011if_/http://example.com/a.css", "2011-06-15"),
        )
        assertEquals(
            "https://web.archive.org/web/20110615if_/http://example.com/",
            TimeCapsule.fetchUrl("example.com", "/", "2011-06-15"),
        )
    }

    @Test fun guestLinksStayHttp() {
        assertEquals(
            """<a href="http://web.archive.org/web/2011if_/http://example.com/">x</a>""",
            TimeCapsule.rewriteForGuest("""<a href="https://web.archive.org/web/2011if_/http://example.com/">x</a>"""),
        )
    }

    @Test fun settingsDefaultOffAndPersist() {
        assertFalse(VmSettings().timeCapsule)
        val s = VmSettings(timeCapsule = true, timeCapsuleDate = "2008-09-23")
        val back = VmSettings.fromJson(s.toJson())
        assertTrue(back.timeCapsule)
        assertEquals("2008-09-23", back.timeCapsuleDate)
    }
}
