/* Ignoring text sidecars in firmware packages, 2026-12-23. GPL-3.0; see NOTICE.md. */
package app.aemu.importer

/**
 * Firmware packages from services such as SamSony often carry a plain-text
 * sidecar next to the real firmware (`info.txt`, `readme.txt`, …). Those
 * files describe the firmware, they are not firmware: the importer skips
 * them wherever it searches a package, so they can never abort an import,
 * and a package that holds nothing but text files is reported as holding
 * no firmware at all. The original package files are never touched.
 *
 * Only package members are affected: a `.txt` that is part of a system
 * folder dump (inside `system/…`) is still copied with the dump, exactly
 * like every other file of the guest's /system.
 */
object FirmwareTextFiles {

    /** True for a package member that is a plain-text sidecar, by extension. */
    fun isTextFile(name: String): Boolean =
        name.replace('\\', '/').substringAfterLast('/').endsWith(".txt", ignoreCase = true)

    /**
     * True when [names] (the file members of a package, directories already
     * filtered out) is non-empty and every member is a text sidecar.
     */
    fun onlyTextFiles(names: Collection<String>): Boolean =
        names.isNotEmpty() && names.all { isTextFile(it) }
}
