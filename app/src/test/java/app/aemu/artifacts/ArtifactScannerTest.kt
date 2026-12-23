/* Firmware artifacts, 2026-12-23. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.artifacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The scanner on a synthetic guest tree: categories, dedupe, small-graphic filtering, desc.txt. */
class ArtifactScannerTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(root: File, rel: String, bytes: ByteArray): File =
        File(root, rel).apply { parentFile.mkdirs(); writeBytes(bytes) }

    private fun zip(root: File, rel: String, entries: Map<String, ByteArray>): File {
        val f = File(root, rel).apply { parentFile.mkdirs() }
        ZipOutputStream(f.outputStream()).use { z ->
            entries.forEach { (name, bytes) ->
                z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry()
            }
        }
        return f
    }

    private fun big(seed: Byte) = ByteArray(40_000) { seed }

    @Test fun findsEveryCategory() {
        val root = tmp.newFolder("root")
        file(root, "system/media/audio/ringtones/Orion.ogg", big(1))
        file(root, "system/media/audio/notifications/Ping.ogg", big(2))
        file(root, "system/media/audio/alarms/Beep.mp3", big(3))
        file(root, "system/media/audio/ringtones/notes.txt", big(4))
        file(root, "system/fonts/Roboto.ttf", big(5))
        file(root, "system/media/default_wallpaper.jpg", big(6))
        zip(root, "system/media/bootanimation.zip", mapOf(
            "desc.txt" to "720 1280 30\np 1 0 part0\np 0 0 part1\n".toByteArray(),
            "part0/000.png" to big(7), "part1/000.png" to big(8)))
        zip(root, "system/framework/framework-res.apk", mapOf(
            "res/drawable-nodpi/default_wallpaper.jpg" to big(9),
            "res/drawable-mdpi/ic_small_wallpaper.png" to ByteArray(2_000) { 1 }, // UI chrome: skipped
            "res/drawable-nodpi/other_big.png" to big(10))) // not a wallpaper name: skipped

        val found = ArtifactScanner.scan(root)
        assertEquals(listOf("Orion.ogg"), found[ArtifactCategory.RINGTONES]!!.map { it.name })
        assertEquals(listOf("Ping.ogg"), found[ArtifactCategory.NOTIFICATIONS]!!.map { it.name })
        assertEquals(listOf("Beep.mp3"), found[ArtifactCategory.ALARMS]!!.map { it.name })
        assertEquals(listOf("Roboto.ttf"), found[ArtifactCategory.FONTS]!!.map { it.name })
        assertEquals(1, found[ArtifactCategory.BOOT_ANIMATION]!!.size)
        assertEquals(setOf("default_wallpaper.jpg"),
            found[ArtifactCategory.WALLPAPERS]!!.map { it.name }.toSet())
        assertEquals(2, found[ArtifactCategory.WALLPAPERS]!!.size) // loose file + framework-res
    }

    @Test fun dedupesIdenticalBytesAndReadsNestedPartitions() {
        val root = tmp.newFolder("root")
        // system-as-root nesting + the same wallpaper in two densities of a wallpaper app
        zip(root, "system/system/app/WallpaperPicker/WallpaperPicker.apk", mapOf(
            "res/drawable-xhdpi/wallpaper_01.jpg" to big(3),
            "res/drawable-xxhdpi/wallpaper_01.jpg" to big(3),
            "res/drawable-nodpi/wallpaper_02.jpg" to big(4)))
        file(root, "oem/media/audio/ringtones/Oem.ogg", big(5))
        val found = ArtifactScanner.scan(root)
        assertEquals(2, found[ArtifactCategory.WALLPAPERS]!!.size)
        assertEquals(listOf("Oem.ogg"), found[ArtifactCategory.RINGTONES]!!.map { it.name })
    }

    @Test fun bootAnimDescParsing() {
        val desc = BootAnimation.parseDesc("1080 1920 24\nc 1 10 part0\np 0 0 part1 #ffffff\n")!!
        assertEquals(1080, desc.width); assertEquals(24, desc.fps)
        assertEquals(listOf("part0", "part1"), desc.parts.map { it.folder })
        assertEquals(10, desc.parts[0].pause)
        assertNull(BootAnimation.parseDesc("not a desc"))
        assertNull(BootAnimation.parseDesc(""))
    }

    @Test fun emptyTreeYieldsEmptyCategories() {
        val found = ArtifactScanner.scan(tmp.newFolder("empty"))
        assertTrue(found.values.all { it.isEmpty() })
        assertEquals(ArtifactCategory.entries.size, found.size)
    }
}
