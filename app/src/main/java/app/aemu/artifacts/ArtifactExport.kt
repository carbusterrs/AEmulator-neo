/* Firmware artifacts, 2026-12-23. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.artifacts

import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import java.io.File

/**
 * Getting an artifact out of the firmware and onto the host: into the gallery / audio library /
 * Downloads through MediaStore, or straight into service as the host's wallpaper or ringtone.
 */
object ArtifactExport {
    private fun mime(item: ArtifactItem): String = when (item.extension) {
        "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"
        "ogg" -> "audio/ogg"; "mp3" -> "audio/mpeg"; "wav" -> "audio/x-wav"
        "m4a", "aac" -> "audio/mp4"; "flac" -> "audio/flac"; "opus" -> "audio/opus"
        "amr" -> "audio/amr"; "mid", "midi" -> "audio/midi"
        "ttf" -> "font/ttf"; "otf" -> "font/otf"; "ttc" -> "font/collection"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }

    /** Inserts the artifact into MediaStore; returns its Uri or null when the insert failed. */
    fun saveToMediaStore(ctx: Context, item: ArtifactItem): Uri? {
        val (collection, relativePath) = when (item.category) {
            ArtifactCategory.WALLPAPERS ->
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES + "/AEmulator Neo"
            ArtifactCategory.RINGTONES, ArtifactCategory.NOTIFICATIONS, ArtifactCategory.ALARMS ->
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to when (item.category) {
                    ArtifactCategory.RINGTONES -> Environment.DIRECTORY_RINGTONES
                    ArtifactCategory.NOTIFICATIONS -> Environment.DIRECTORY_NOTIFICATIONS
                    else -> Environment.DIRECTORY_ALARMS
                }
            else -> // fonts and the boot animation zip land in Downloads (API 29+ collection)
                if (Build.VERSION.SDK_INT >= 29) MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS
                else MediaStore.Files.getContentUri("external") to Environment.DIRECTORY_DOWNLOADS
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime(item))
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            when (item.category) {
                ArtifactCategory.RINGTONES -> put(MediaStore.Audio.Media.IS_RINGTONE, 1)
                ArtifactCategory.NOTIFICATIONS -> put(MediaStore.Audio.Media.IS_NOTIFICATION, 1)
                ArtifactCategory.ALARMS -> put(MediaStore.Audio.Media.IS_ALARM, 1)
                else -> Unit
            }
        }
        val uri = runCatching { ctx.contentResolver.insert(collection, values) }.getOrNull() ?: return null
        val ok = runCatching {
            ctx.contentResolver.openOutputStream(uri)?.use { out -> item.open().use { it.copyTo(out) } }
                ?: error("no output stream")
            if (Build.VERSION.SDK_INT >= 29) ctx.contentResolver.update(uri,
                ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }.isSuccess
        if (!ok) runCatching { ctx.contentResolver.delete(uri, null, null) }
        return if (ok) uri else null
    }

    fun setWallpaper(ctx: Context, item: ArtifactItem): Boolean = runCatching {
        val bmp = BitmapFactory.decodeStream(item.open()) ?: return false
        WallpaperManager.getInstance(ctx).setBitmap(bmp)
        true
    }.getOrDefault(false)

    /** True when the app may change the default ringtone (the WRITE_SETTINGS special access). */
    fun canWriteSettings(ctx: Context): Boolean = Settings.System.canWrite(ctx)

    fun writeSettingsIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName))

    /**
     * Saves the sound into the audio library and makes it the host default of its kind.
     * Returns false when the save failed or the WRITE_SETTINGS access is missing.
     */
    fun setAsDefaultSound(ctx: Context, item: ArtifactItem): Boolean {
        if (!canWriteSettings(ctx)) return false
        val uri = saveToMediaStore(ctx, item) ?: return false
        val type = when (item.category) {
            ArtifactCategory.NOTIFICATIONS -> RingtoneManager.TYPE_NOTIFICATION
            ArtifactCategory.ALARMS -> RingtoneManager.TYPE_ALARM
            else -> RingtoneManager.TYPE_RINGTONE
        }
        return runCatching { RingtoneManager.setActualDefaultRingtoneUri(ctx, type, uri); true }
            .getOrDefault(false)
    }

    /** Extracts an artifact to a cache file (font preview, boot animation frames). */
    fun extractToCache(ctx: Context, item: ArtifactItem): File {
        val dir = File(ctx.cacheDir, "artifacts").apply { mkdirs() }
        val f = File(dir, item.name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        if (!f.isFile || f.length() != item.sizeBytes)
            item.open().use { input -> f.outputStream().use { input.copyTo(it) } }
        return f
    }
}
