package app.aemu.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {

    private val entries = listOf(
        SettingsEntry(DeviceSettingsCategory.NETWORK, 1, "kapsula czasu time capsule wayback"),
        SettingsEntry(DeviceSettingsCategory.PERFORMANCE, 2, "ram pamiec memory"),
        SettingsEntry(DeviceSettingsCategory.SCREEN, 3, "ekran rozdzielczosc resolution"),
    )
    private val titles = mapOf(1 to "Kapsuła czasu", 2 to "Pamięć RAM", 3 to "Ekran gościa")

    @Test
    fun polishDiacriticsAreIgnored() {
        val r = SettingsSearch.filter(entries, "kapsula") { titles[it.titleRes]!! }
        assertEquals(1, r.size)
        assertEquals(DeviceSettingsCategory.NETWORK, r[0].category)
    }

    @Test
    fun englishTermMatches() {
        val r = SettingsSearch.filter(entries, "resolution") { titles[it.titleRes]!! }
        assertEquals(1, r.size)
        assertEquals(DeviceSettingsCategory.SCREEN, r[0].category)
    }

    @Test
    fun allWordsMustMatch() {
        assertTrue(SettingsSearch.filter(entries, "kapsula ram") { titles[it.titleRes]!! }.isEmpty())
    }

    @Test
    fun blankQueryMatchesNothing() {
        assertTrue(SettingsSearch.filter(entries, "  ") { titles[it.titleRes]!! }.isEmpty())
    }
}
