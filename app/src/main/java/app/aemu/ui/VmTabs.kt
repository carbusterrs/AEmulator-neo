package app.aemu.ui

import java.io.File
import java.io.RandomAccessFile

/**
 * Tabs of opened devices (VM tab bar) with true multitasking: every tab owns
 * a process slot 1..4 (:vm, :vm2, :vm3, :vm4), so all opened guests keep
 * running at the same time. Switching tabs only brings another slot's task
 * to the front; it never stops, pauses or restarts the other machines.
 * The registry is a plain file so the library process and every VM slot
 * process see the same tabs; a file lock serializes writers across processes.
 */
data class VmTab(val id: String, val name: String, val slot: Int = 0)

object VmTabs {
    const val MAX_TABS = 4

    /** Smallest free process slot (1..4), or 0 when every slot is taken. */
    fun freeSlot(tabs: List<VmTab>): Int =
        (1..MAX_TABS).firstOrNull { s -> tabs.none { it.slot == s } } ?: 0

    /**
     * Adds [tab] (or refreshes its name), allocating a process slot when the
     * tab has none or its slot is taken by another device. An existing tab
     * keeps its slot. Returns null when the tab limit is reached.
     */
    fun open(tabs: List<VmTab>, tab: VmTab): List<VmTab>? {
        val existing = tabs.indexOfFirst { it.id == tab.id }
        if (existing >= 0) {
            val kept = if (tabs[existing].slot in 1..MAX_TABS) tabs[existing].slot else freeSlot(tabs)
            return tabs.toMutableList().also { it[existing] = tab.copy(slot = kept) }
        }
        if (tabs.size >= MAX_TABS) return null
        val slot = if (tab.slot in 1..MAX_TABS && tabs.none { it.slot == tab.slot }) tab.slot else freeSlot(tabs)
        if (slot == 0) return null
        return tabs + tab.copy(slot = slot)
    }

    fun close(tabs: List<VmTab>, id: String): List<VmTab> = tabs.filterNot { it.id == id }

    fun encode(tabs: List<VmTab>): String =
        tabs.joinToString("\n") { "${it.id}\t${it.slot}\t${it.name.replace('\t', ' ').replace('\n', ' ')}" }

    /** Reads the current 3-column format and the older 2-column one (slots assigned in order). */
    fun decode(text: String): List<VmTab> {
        val out = ArrayList<VmTab>()
        for (line in text.lineSequence()) {
            val parts = line.split('\t')
            val tab = when {
                parts.size >= 3 && parts[0].isNotBlank() ->
                    VmTab(parts[0], parts.drop(2).joinToString(" "), parts[1].toIntOrNull() ?: 0)
                parts.size == 2 && parts[0].isNotBlank() -> VmTab(parts[0], parts[1])
                else -> null
            } ?: continue
            if (out.any { it.id == tab.id }) continue
            val slot = if (tab.slot in 1..MAX_TABS && out.none { it.slot == tab.slot }) tab.slot else freeSlot(out)
            if (slot == 0) break
            out += tab.copy(slot = slot)
            if (out.size >= MAX_TABS) break
        }
        return out
    }
}

/** File-backed tab registry shared between processes, guarded by a file lock. */
class VmTabStore(private val file: File) {
    private fun <T> locked(block: () -> T): T {
        file.parentFile?.mkdirs()
        val lockFile = File(file.parentFile, file.name + ".lock")
        return RandomAccessFile(lockFile, "rw").use { raf ->
            val lock = raf.channel.lock()
            try { block() } finally { runCatching { lock.release() } }
        }
    }

    fun load(): List<VmTab> = runCatching {
        if (file.exists()) VmTabs.decode(file.readText()) else emptyList()
    }.getOrDefault(emptyList())

    private fun saveLocked(tabs: List<VmTab>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + "." + android.os.Process.myPid() + ".tmp")
        tmp.writeText(VmTabs.encode(tabs))
        if (!tmp.renameTo(file)) { file.writeText(VmTabs.encode(tabs)); tmp.delete() }
    }

    fun save(tabs: List<VmTab>) { runCatching { locked { saveLocked(tabs) } } }

    /** Registers [tab] and returns it with its slot; null when the limit is reached and the tab is new. */
    fun open(tab: VmTab): VmTab? = runCatching {
        locked {
            val next = VmTabs.open(load(), tab) ?: return@locked null
            saveLocked(next)
            next.first { it.id == tab.id }
        }
    }.getOrNull()

    fun close(id: String) { runCatching { locked { saveLocked(VmTabs.close(load(), id)) } } }
}
