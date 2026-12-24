/* AEmulator Sunset addition, 2026-10-02. GPL-3.0; see LICENSE. */
package app.aemu.core

internal object GuestWriterPolicy {
    /**
     * With [imageId] set, only writers of that image count (other tabs may
     * keep running). Without it, any guest writer counts (restore path).
     */
    fun matches(command: String, packageName: String, imagesPath: String, imageId: String? = null): Boolean {
        val helper = listOf("libqemu", "libbinderd", "libdhdrun", "libglserverd").any(command::contains)
        if (imageId != null) return helper && command.contains("$imagesPath/$imageId/")
        return (command.contains("$imagesPath/") && helper) ||
            command.startsWith("$packageName:binder") || command.startsWith("$packageName:gl")
    }
}
