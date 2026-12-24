/* AEmulator Sunset addition, 2026-10-02. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException

/** Advisory lease shared by a VM slot process and the library. Kernel releases
 * it on process death. A leftover ID file alone never means that a guest is
 * running. Each slot (1..4) publishes its own files, so the library and the
 * tab bar can show every running guest, not just one. */
internal class LiveVmStatus(private val directory: File, private val slot: Int = 1) {
    private val lockFile get() = File(directory, "live-vm-$slot.lock")
    private val idFile get() = File(directory, "live-vm-$slot.id")
    private val stateFile get() = File(directory, "live-vm-$slot.state")
    private var handle: RandomAccessFile? = null
    private var lease: FileLock? = null

    @Synchronized fun publish(id: String, active: Boolean, state: String = "") {
        if (!active) { close(); return }
        if (lease?.isValid != true) {
            directory.mkdirs()
            val opened = RandomAccessFile(lockFile, "rw")
            try {
                val acquired = opened.channel.tryLock() ?: error("VM status lease already held")
                handle = opened; lease = acquired
            } catch (t: Throwable) { opened.close(); handle = null; lease = null; throw t }
        }
        runCatching { idFile.writeText(id) }
        if (state.isNotEmpty()) runCatching { stateFile.writeText(state) }
    }

    @Synchronized fun close() {
        try { lease?.release() } finally { lease = null; handle?.close(); handle = null }
    }

    /** The device running in this slot, or null when the slot process is gone. */
    fun activeId(): String? = runCatching {
        if (!lockFile.isFile) return@runCatching null
        RandomAccessFile(lockFile, "rw").use { reader ->
            val probe = try { reader.channel.tryLock() } catch (_: OverlappingFileLockException) { null }
            if (probe != null) { probe.release(); null }
            else idFile.readText().trim().takeIf { it.isNotEmpty() }
        }
    }.getOrNull()

    /** Last published guest state name for this slot ("" when unknown). */
    fun activeState(): String = runCatching {
        if (activeId() == null) "" else stateFile.readText().trim()
    }.getOrDefault("")

    companion object {
        /** slot -> device id for every guest running right now. */
        fun activeIds(directory: File): Map<Int, String> =
            (1..4).mapNotNull { s -> LiveVmStatus(directory, s).activeId()?.let { s to it } }.toMap()

        /** device id -> guest state name for every guest running right now. */
        fun activeStates(directory: File): Map<String, String> =
            (1..4).mapNotNull { s ->
                val st = LiveVmStatus(directory, s)
                st.activeId()?.let { it to st.activeState() }
            }.toMap()
    }
}
