package app.aemu.ui

import java.io.File

/**
 * Tabs of opened devices (VM tab bar).
 *
 * The engine keeps exactly one machine per :vm process (native globals, the
 * GL bridge and the storage lease are all singletons), so only the active
 * tab's guest actually runs. Other tabs are paused: their guest is stopped
 * and boots again when the tab is selected. The registry is a plain file so
 * the library process and the :vm process see the same tabs.
 */
data class VmTab(val id: String, val name: String)

object VmTabs {
    const val MAX_TABS = 4

    /** Adds [tab] (or refreshes its name); returns null when the tab limit is reached. */
    fun open(tabs: List<VmTab>, tab: VmTab): List<VmTab>? {
        val existing = tabs.indexOfFirst { it.id == tab.id }
        if (existing >= 0) return tabs.toMutableList().also { it[existing] = tab }
        if (tabs.size >= MAX_TABS) return null
        return tabs + tab
    }

    fun close(tabs: List<VmTab>, id: String): List<VmTab> = tabs.filterNot { it.id == id }

    fun encode(tabs: List<VmTab>): String =
        tabs.joinToString("\n") { "${it.id}\t${it.name.replace('\t', ' ').replace('\n', ' ')}" }

    fun decode(text: String): List<VmTab> = text.lineSequence().mapNotNull { line ->
        val parts = line.split('\t', limit = 2)
        if (parts.size == 2 && parts[0].isNotBlank()) VmTab(parts[0], parts[1]) else null
    }.distinctBy { it.id }.take(MAX_TABS).toList()
}

/** File-backed tab registry shared between processes. */
class VmTabStore(private val file: File) {
    @Synchronized fun load(): List<VmTab> =
        runCatching { if (file.exists()) VmTabs.decode(file.readText()) else emptyList() }.getOrDefault(emptyList())

    @Synchronized fun save(tabs: List<VmTab>) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(VmTabs.encode(tabs))
            tmp.renameTo(file)
        }
    }

    /** Registers [tab]; false when the limit is reached and the tab is new. */
    @Synchronized fun open(tab: VmTab): Boolean {
        val next = VmTabs.open(load(), tab) ?: return false
        save(next)
        return true
    }

    @Synchronized fun close(id: String) = save(VmTabs.close(load(), id))
}
