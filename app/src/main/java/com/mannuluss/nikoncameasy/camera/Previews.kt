package com.mannuluss.nikoncameasy.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.util.LruCache
import com.mannuluss.nikoncameasy.log.AppLog
import com.mannuluss.nikoncameasy.ptp.CameraObject
import com.mannuluss.nikoncameasy.ptp.PtpIpClient
import com.mannuluss.nikoncameasy.ptp.TransferCancelledException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Medium/high-quality photo previews and video playback files, cached in memory/disk. */
class Previews(ctx: Context) {
    private val photoDir = File(ctx.cacheDir, "preview").apply { mkdirs() }
    private val videoDir = File(ctx.cacheDir, "video").apply { mkdirs() }
    private val mem = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Nikon GetLargeThumb (fast, ~1 MP). */
    suspend fun medium(c: PtpIpClient, obj: CameraObject): Bitmap? {
        val key = "M:" + obj.dedupKey
        mem.get(key)?.let { return it }
        val bytes = c.getLargeThumbnail(obj.handle) ?: return null
        val bmp = withContext(Dispatchers.Default) {
            decode(MAX_SIDE) { ByteArrayInputStream(bytes) }
        } ?: return null
        mem.put(key, bmp)
        return bmp
    }

    /** Full JPEG downloaded to cache, decoded down to screen-ish size with EXIF rotation. */
    suspend fun full(c: PtpIpClient, obj: CameraObject, onProgress: (Long, Long) -> Unit): Bitmap? {
        val key = "H:" + obj.dedupKey
        mem.get(key)?.let { return it }
        val file = File(photoDir, hash(obj.dedupKey) + ".jpg")
        if (file.length() != obj.sizeBytes) {
            download(c, obj, file, onProgress)
            trim(photoDir, keep = 10)
        }
        val bmp = withContext(Dispatchers.Default) { decode(MAX_SIDE) { file.inputStream() } } ?: return null
        mem.put(key, bmp)
        return bmp
    }

    suspend fun video(c: PtpIpClient, obj: CameraObject, onProgress: (Long, Long) -> Unit): File {
        val file = File(videoDir, obj.fileName)
        if (file.length() == obj.sizeBytes) return file
        videoDir.listFiles()?.forEach { it.delete() } // keep only one video around
        download(c, obj, file, onProgress)
        return file
    }

    private suspend fun download(c: PtpIpClient, obj: CameraObject, target: File, onProgress: (Long, Long) -> Unit) {
        val job = currentCoroutineContext()[Job]
        val tmp = File(target.parentFile, target.name + ".part")
        try {
            tmp.outputStream().buffered(256 * 1024).use { out ->
                c.downloadObject(obj, out, onProgress, isCancelled = { job?.isActive == false })
            }
            if (!tmp.renameTo(target)) throw java.io.IOException("No se pudo guardar ${target.name} en caché")
        } catch (e: TransferCancelledException) {
            tmp.delete()
            AppLog.i("Camera", "Vista previa de ${obj.fileName} cancelada")
            throw CancellationException("cancelada")
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
    }

    private fun trim(dir: File, keep: Int) {
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(keep)?.forEach { it.delete() }
    }

    private fun hash(s: String) =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        private const val MAX_SIDE = 2048

        /** Decodes with inSampleSize so the longest side is ~[maxSide], then applies EXIF orientation. */
        fun decode(maxSide: Int, open: () -> InputStream): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open().use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val bmp = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
                ?: return null
            val orientation = try {
                open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
            val degrees = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> return bmp
            }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees) }, true)
            if (rotated !== bmp) bmp.recycle()
            return rotated
        }
    }
}
