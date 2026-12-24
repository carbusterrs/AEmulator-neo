/* AEmulator Sunset addition, 2026-10-02. GPL-3.0; see LICENSE. */
package app.aemu.core

import app.aemu.R
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock

/** Separate from UI status: even failed/stopping guests may still have writers.
 * A VM retains the lease of ITS OWN image until process death; reset/export of
 * that image takes the same lease. Other images (other tabs/slots) are not
 * blocked, which is what allows up to four guests to run at the same time. */
internal class VmStorageLease(directory: File, imageId: String = "") : AutoCloseable {
    companion object {
        private val leases = HashMap<String, VmStorageLease>()
        /** Used only in a VM slot process. Retained across Activity recreation and released by the kernel. */
        @Synchronized fun forVm(directory: File, imageId: String = ""): VmStorageLease =
            leases.getOrPut(imageId) { VmStorageLease(directory, imageId) }
    }
    private val file = File(directory, if (imageId.isEmpty()) "vm-storage.lock" else "vm-storage-$imageId.lock")
    private var handle: RandomAccessFile? = null
    private var lock: FileLock? = null
    @Synchronized fun acquire() {
        if (lock?.isValid == true) return
        file.parentFile!!.mkdirs()
        val opened = RandomAccessFile(file, "rw")
        try {
            lock = opened.channel.tryLock() ?: localizedError("Shut down this VM before modifying or exporting its files", R.string.err_shut_down_all_vms_before_modifying)
            handle = opened
        } catch (t: Throwable) { opened.close(); throw t }
    }
    @Synchronized override fun close() {
        try { lock?.release() } finally { lock = null; handle?.close(); handle = null }
    }
}
