/* Firmware artifacts, 2026-12-23. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.artifacts

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile

/** What kind of keepsake an artifact is; the UI shows one tab per category. */
enum class ArtifactCategory { WALLPAPERS, RINGTONES, NOTIFICATIONS, ALARMS, BOOT_ANIMATION, FONTS }

/**
 * One artifact found in a device's unpacked firmware. The bytes either live in a plain file of the
 * guest tree or inside an APK (vendor wallpapers hide in framework-res and skin APKs).
 */
class ArtifactItem(
    val name: String,
    val category: ArtifactCategory,
    val sizeBytes: Long,
    /** guest-relative origin, e.g. "system/media/audio/ringtones/Orion.ogg" — shown as a subtitle */
    val origin: String,
    private val file: File? = null,
    private val zipFile: File? = null,
    private val zipEntry: String? = null,
) {
    fun open(): InputStream =
        if (zipFile != null && zipEntry != null) {
            val zip = ZipFile(zipFile)
            val entry = zip.getEntry(zipEntry) ?: run { zip.close(); error("entry gone: $zipEntry") }
            val raw = zip.getInputStream(entry)
            // close the archive together with the stream
            object : InputStream() {
                override fun read() = raw.read()
                override fun read(b: ByteArray, off: Int, len: Int) = raw.read(b, off, len)
                override fun close() { runCatching { raw.close() }; runCatching { zip.close() } }
            }
        } else (file ?: error("artifact without a source")).inputStream()

    fun readBytes(limit: Long = 64L shl 20): ByteArray {
        require(sizeBytes <= limit) { "artifact too large: $sizeBytes" }
        return open().use { it.readBytes() }
    }

    val extension: String get() = name.substringAfterLast('.', "").lowercase()
}

/** Parsed bootanimation.zip desc.txt: canvas size, fps and the part list in play order. */
data class BootAnimDesc(val width: Int, val height: Int, val fps: Int, val parts: List<Part>) {
    data class Part(val type: Char, val count: Int, val pause: Int, val folder: String)
}

object BootAnimation {
    /** desc.txt: first line "width height fps", then "type count pause folder [fade]" lines. */
    fun parseDesc(text: String): BootAnimDesc? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return null
        val head = lines[0].split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }
        if (head.size < 3) return null
        val parts = lines.drop(1).mapNotNull { line ->
            val f = line.split(Regex("\\s+"))
            if (f.size < 4) null else BootAnimDesc.Part(
                type = f[0].firstOrNull() ?: return@mapNotNull null,
                count = f[1].toIntOrNull() ?: 0,
                pause = f[2].toIntOrNull() ?: 0,
                folder = f[3].trim('/'),
            )
        }
        if (parts.isEmpty()) return null
        return BootAnimDesc(head[0], head[1], head[2].coerceIn(1, 60), parts)
    }

    /** Frame entry names of [zip] in play order (parts in desc order, frames sorted by name). */
    fun frames(zip: File): Pair<BootAnimDesc, List<String>>? = runCatching {
        ZipFile(zip).use { z ->
            val descEntry = z.getEntry("desc.txt") ?: return null
            val desc = parseDesc(z.getInputStream(descEntry).readBytes().decodeToString()) ?: return null
            val names = z.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList()
            val ordered = desc.parts.flatMap { part ->
                names.filter { it.startsWith(part.folder + "/") && isImage(it) }.sorted()
            }
            if (ordered.isEmpty()) null else desc to ordered
        }
    }.getOrNull()

    fun isImage(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "webp")
}

/**
 * Finds the keepsakes of an imported firmware — wallpapers, sounds, boot animation, fonts — in the
 * device's unpacked guest tree, without booting the VM. Pure file logic (no Android APIs) so it is
 * unit-testable on a synthetic tree.
 *
 * Partition layout as the importer stores it: the guest root holds system/ (system-as-root firmware
 * nests the real system in system/system), vendor/ or system/vendor, product and system_ext under
 * system/, plus odm/ and oem/. Every candidate base is scanned once (canonical-path dedupe, so
 * symlinked partitions are not walked twice).
 */
object ArtifactScanner {
    private val AUDIO_EXT = setOf("ogg", "mp3", "wav", "m4a", "aac", "flac", "opus", "amr", "mid", "midi")
    private val IMAGE_EXT = setOf("png", "jpg", "jpeg", "webp")
    private val FONT_EXT = setOf("ttf", "otf", "ttc")
    /** APK wallpaper candidates smaller than this are UI chrome, not wallpapers. */
    const val MIN_APK_WALLPAPER_BYTES = 30_000L
    const val MAX_WALLPAPERS = 300
    private const val MAX_PER_APK = 60

    fun scan(root: File): Map<ArtifactCategory, List<ArtifactItem>> {
        val bases = bases(root)
        val out = LinkedHashMap<ArtifactCategory, MutableList<ArtifactItem>>()
        fun add(item: ArtifactItem) { out.getOrPut(item.category) { mutableListOf() }.add(item) }

        for ((base, label) in bases) {
            // sounds: media/audio/<kind>
            for ((folder, cat) in listOf(
                "ringtones" to ArtifactCategory.RINGTONES,
                "notifications" to ArtifactCategory.NOTIFICATIONS,
                "alarms" to ArtifactCategory.ALARMS,
            )) {
                File(base, "media/audio/$folder").listFiles().orEmpty()
                    .filter { it.isFile && it.extension.lowercase() in AUDIO_EXT }
                    .forEach { add(ArtifactItem(it.name, cat, it.length(), "$label/media/audio/$folder/${it.name}", file = it)) }
            }
            // loose wallpapers shipped as files
            for (dir in listOf("media/wallpaper", "media/wallpapers", "media")) {
                File(base, dir).listFiles().orEmpty()
                    .filter { it.isFile && it.extension.lowercase() in IMAGE_EXT && "wallpaper" in it.name.lowercase() }
                    .forEach { add(ArtifactItem(it.name, ArtifactCategory.WALLPAPERS, it.length(), "$label/$dir/${it.name}", file = it)) }
            }
            // boot animation (vendor variants included)
            for (rel in listOf("media/bootanimation.zip", "media/bootanimation/bootanimation.zip")) {
                val f = File(base, rel)
                if (f.isFile && BootAnimation.frames(f) != null)
                    add(ArtifactItem(f.name, ArtifactCategory.BOOT_ANIMATION, f.length(), "$label/$rel", file = f))
            }
            // fonts
            File(base, "fonts").listFiles().orEmpty()
                .filter { it.isFile && it.extension.lowercase() in FONT_EXT }
                .forEach { add(ArtifactItem(it.name, ArtifactCategory.FONTS, it.length(), "$label/fonts/${it.name}", file = it)) }
            // wallpapers inside APKs: framework-res plus vendor/skin apps
            for (apk in apks(base)) scanApkWallpapers(apk, label).forEach(::add)
        }

        // dedupe identical bytes (the same wallpaper ships in several densities/APKs), sort by name
        return ArtifactCategory.entries.associateWith { cat ->
            val seen = HashSet<String>()
            out[cat].orEmpty()
                .sortedWith(compareBy({ it.name.lowercase() }, { -it.sizeBytes }))
                .filter { item -> seen.add(hashOf(item)) }
                .let { if (cat == ArtifactCategory.WALLPAPERS) it.take(MAX_WALLPAPERS) else it }
        }
    }

    /** Candidate partition roots under the guest [root], canonical-deduped, with a display label. */
    internal fun bases(root: File): List<Pair<File, String>> {
        val candidates = listOf(
            "system" to "system",
            "system/system" to "system",
            "vendor" to "vendor",
            "system/vendor" to "vendor",
            "product" to "product",
            "system/product" to "product",
            "system_ext" to "system_ext",
            "system/system_ext" to "system_ext",
            "odm" to "odm",
            "oem" to "oem",
        )
        val seen = HashSet<String>()
        return candidates.mapNotNull { (rel, label) ->
            val dir = File(root, rel)
            if (!dir.isDirectory) null
            else dir.canonicalFile.takeIf { seen.add(it.path) }?.let { it to label }
        }
    }

    /** framework-res and the apps that plausibly carry wallpapers (not every APK on the system). */
    private fun apks(base: File): List<File> {
        val found = mutableListOf<File>()
        File(base, "framework/framework-res.apk").takeIf { it.isFile }?.let { found.add(it) }
        for (dirName in listOf("app", "priv-app")) {
            File(base, dirName).listFiles().orEmpty().forEach { entry ->
                val apks = when {
                    entry.isFile && entry.extension.equals("apk", true) -> listOf(entry)
                    entry.isDirectory -> entry.listFiles().orEmpty()
                        .filter { it.isFile && it.extension.equals("apk", true) }
                    else -> emptyList()
                }
                apks.filter { apk ->
                    val n = (entry.name + "/" + apk.name).lowercase()
                    listOf("wallpaper", "launcher", "theme", "home", "framework", "systemui", "keyguard", "lockscreen")
                        .any { it in n }
                }.forEach { found.add(it) }
            }
        }
        return found.distinctBy { it.canonicalPath }
    }

    private fun scanApkWallpapers(apk: File, label: String): List<ArtifactItem> = runCatching {
        ZipFile(apk).use { zip ->
            zip.entries().asSequence()
                .filter { e ->
                    !e.isDirectory && e.size >= MIN_APK_WALLPAPER_BYTES &&
                        e.name.startsWith("res/drawable") &&
                        e.name.substringAfterLast('.', "").lowercase() in IMAGE_EXT &&
                        // named wallpapers anywhere; in a wallpaper app any big drawable counts
                        ("wallpaper" in e.name.lowercase() || "wallpaper" in apk.name.lowercase())
                }
                .sortedByDescending { it.size }
                .take(MAX_PER_APK)
                .map { e ->
                    ArtifactItem(
                        name = e.name.substringAfterLast('/'),
                        category = ArtifactCategory.WALLPAPERS,
                        sizeBytes = e.size,
                        origin = "$label/…/${apk.name}!${e.name}",
                        zipFile = apk, zipEntry = e.name,
                    )
                }
                .toList()
        }
    }.getOrDefault(emptyList())

    private fun hashOf(item: ArtifactItem): String = runCatching {
        val md = MessageDigest.getInstance("SHA-1")
        item.open().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrDefault(item.origin + item.sizeBytes)
}
