package com.mannuluss.nikoncameasy.storage

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import com.mannuluss.nikoncameasy.data.Settings
import com.mannuluss.nikoncameasy.ptp.CameraObject
import com.mannuluss.nikoncameasy.ptp.MediaKind
import com.mannuluss.nikoncameasy.ptp.PtpIpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.IOException

/** Streams a camera object straight into MediaStore (DCIM/NikonD5600 or Pictures/NikonD5600). */
class MediaSaver(ctx: Context, private val settings: Settings) {
    private val resolver = ctx.contentResolver

    suspend fun save(
        client: PtpIpClient,
        obj: CameraObject,
        onProgress: (Long, Long) -> Unit,
        isCancelled: () -> Boolean,
    ): android.net.Uri = withContext(Dispatchers.IO) {
        val name = obj.fileName
        val video = obj.kind == MediaKind.VIDEO
        val mime = when {
            name.endsWith(".NEF", true) || name.endsWith(".NRW", true) -> "image/x-nikon-nef"
            name.endsWith(".MOV", true) -> "video/quicktime"
            name.endsWith(".MP4", true) -> "video/mp4"
            else -> "image/jpeg"
        }
        val base = if (settings.destination == "Pictures") "Pictures" else "DCIM"
        val rel = if (video && base == "Pictures") "Movies" else base // Video collection doesn't allow Pictures/
        val collection = if (video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$rel/NikonD5600/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("MediaStore rechazó crear $name")
        try {
            val os = resolver.openOutputStream(uri) ?: throw IOException("No se pudo abrir $name para escribir")
            BufferedOutputStream(os, 256 * 1024).use { out ->
                client.downloadObject(obj, out, onProgress, isCancelled)
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Throwable) {
            try { resolver.delete(uri, null, null) } catch (_: Exception) {}
            throw e
        }
    }
}
