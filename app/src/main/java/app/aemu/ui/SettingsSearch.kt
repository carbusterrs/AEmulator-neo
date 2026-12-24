package app.aemu.ui

import app.aemu.R
import java.text.Normalizer

/** Categories of the per-device settings sheet. */
enum class DeviceSettingsCategory {
    SCREEN, PERFORMANCE, NETWORK, HARDWARE, SYSTEM, RADIO, IDENTITY, ADVANCED, CONTROLS, DATA
}

/** One searchable device-settings entry. [terms] carries Polish and English
 * names so search works in both languages regardless of the app locale. */
data class SettingsEntry(
    val category: DeviceSettingsCategory,
    val titleRes: Int,
    val terms: String,
)

object SettingsSearch {
    /** Lowercases and strips diacritics (including Polish ł, which Unicode
     * decomposition does not split). */
    fun normalize(text: String): String {
        val lowered = text.lowercase().replace('ł', 'l').replace('đ', 'd')
        return Normalizer.normalize(lowered, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
    }

    fun filter(entries: List<SettingsEntry>, query: String, titleOf: (SettingsEntry) -> String): List<SettingsEntry> {
        val q = normalize(query).trim()
        if (q.isEmpty()) return emptyList()
        val words = q.split(Regex("\\s+"))
        return entries.filter { entry ->
            val haystack = normalize(titleOf(entry) + " " + entry.terms)
            words.all { it in haystack }
        }
    }
}

/** Searchable device settings; titles come from resources, [SettingsEntry.terms]
 * adds the other language's name. */
fun deviceSettingsEntries(): List<SettingsEntry> = listOf(
    SettingsEntry(DeviceSettingsCategory.SCREEN, R.string.vs_screen, "ekran goscia rozdzielczosc resolution display width height dpi szerokosc wysokosc"),
    SettingsEntry(DeviceSettingsCategory.PERFORMANCE, R.string.vs_gpu, "gpu grafika graphics akceleracja"),
    SettingsEntry(DeviceSettingsCategory.PERFORMANCE, R.string.vs_ram, "ram pamiec memory"),
    SettingsEntry(DeviceSettingsCategory.PERFORMANCE, R.string.vs_jit, "jit"),
    SettingsEntry(DeviceSettingsCategory.PERFORMANCE, R.string.vs_thermal, "termiczny thermal temperatura"),
    SettingsEntry(DeviceSettingsCategory.NETWORK, R.string.vs_proxy, "proxy siec network internet"),
    SettingsEntry(DeviceSettingsCategory.NETWORK, R.string.vs_time_capsule, "kapsula czasu time capsule wayback data date"),
    SettingsEntry(DeviceSettingsCategory.NETWORK, R.string.vs_wifi, "wifi wi-fi siec network ssid haslo password"),
    SettingsEntry(DeviceSettingsCategory.HARDWARE, R.string.vs_vibration, "wibracje vibration"),
    SettingsEntry(DeviceSettingsCategory.HARDWARE, R.string.vs_host_battery, "bateria battery"),
    SettingsEntry(DeviceSettingsCategory.HARDWARE, R.string.vs_camera, "kamera camera aparat"),
    SettingsEntry(DeviceSettingsCategory.HARDWARE, R.string.vs_microphone, "mikrofon microphone"),
    SettingsEntry(DeviceSettingsCategory.HARDWARE, R.string.vs_bluetooth, "bluetooth"),
    SettingsEntry(DeviceSettingsCategory.SYSTEM, R.string.vs_skip_setup, "pomin konfiguracje setup wizard kreator"),
    SettingsEntry(DeviceSettingsCategory.SYSTEM, R.string.vs_disable_google, "google aplikacje apps wylacz disable"),
    SettingsEntry(DeviceSettingsCategory.RADIO, R.string.vs_radio_title, "radio sim imei modem siec komorkowa cellular"),
    SettingsEntry(DeviceSettingsCategory.IDENTITY, R.string.vs_serial, "numer seryjny serial"),
    SettingsEntry(DeviceSettingsCategory.IDENTITY, R.string.vs_kernel, "kernel jadro"),
    SettingsEntry(DeviceSettingsCategory.IDENTITY, R.string.vs_baseband, "baseband modem"),
    SettingsEntry(DeviceSettingsCategory.ADVANCED, R.string.vs_qemu_args, "qemu opcje options argumenty"),
    SettingsEntry(DeviceSettingsCategory.ADVANCED, R.string.vs_recovery, "recovery twrp"),
    SettingsEntry(DeviceSettingsCategory.ADVANCED, R.string.vs_ota, "ota aktualizacja update"),
    SettingsEntry(DeviceSettingsCategory.CONTROLS, R.string.vs_nav, "pasek nawigacji navigation bar przyciski"),
    SettingsEntry(DeviceSettingsCategory.CONTROLS, R.string.vs_awake, "ekran wlaczony keep screen on"),
    SettingsEntry(DeviceSettingsCategory.CONTROLS, R.string.vs_single, "dotyk touch pojedynczy single"),
    SettingsEntry(DeviceSettingsCategory.DATA, R.string.vm_reset_data, "reset danych data usun wipe"),
)
