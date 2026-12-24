package app.aemu.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VmTabsTest {
    @Test fun openAddsAndRefreshes() {
        var tabs = VmTabs.open(emptyList(), VmTab("a", "Galaxy S3"))!!
        tabs = VmTabs.open(tabs, VmTab("b", "Xperia X10"))!!
        assertEquals(listOf("a", "b"), tabs.map { it.id })
        tabs = VmTabs.open(tabs, VmTab("a", "Galaxy S3 Neo"))!!
        assertEquals(2, tabs.size)
        assertEquals("Galaxy S3 Neo", tabs[0].name)
    }

    @Test fun limitRejectsNewTabButNotExisting() {
        var tabs = emptyList<VmTab>()
        repeat(VmTabs.MAX_TABS) { tabs = VmTabs.open(tabs, VmTab("id$it", "D$it"))!! }
        assertNull(VmTabs.open(tabs, VmTab("new", "New")))
        assertEquals(VmTabs.MAX_TABS, VmTabs.open(tabs, VmTab("id0", "Renamed"))!!.size)
    }

    @Test fun closeRemovesOnlyThatTab() {
        val tabs = listOf(VmTab("a", "A"), VmTab("b", "B"))
        assertEquals(listOf(VmTab("b", "B")), VmTabs.close(tabs, "a"))
        assertEquals(tabs, VmTabs.close(tabs, "missing"))
    }

    @Test fun encodeDecodeRoundTrip() {
        val tabs = listOf(VmTab("a", "Galaxy\tS3"), VmTab("b", "Xperia X10"))
        val decoded = VmTabs.decode(VmTabs.encode(tabs))
        assertEquals(listOf("a", "b"), decoded.map { it.id })
        assertEquals("Galaxy S3", decoded[0].name)
        assertEquals(emptyList<VmTab>(), VmTabs.decode(""))
        assertEquals(emptyList<VmTab>(), VmTabs.decode("garbage without tab"))
    }
}
