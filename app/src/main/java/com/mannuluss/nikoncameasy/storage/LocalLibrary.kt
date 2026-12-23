package com.mannuluss.nikoncameasy.storage

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import com.mannuluss.nikoncameasy.camera.MetaParser
import com.mannuluss.nikoncameasy.camera.PhotoMeta
import com.mannuluss.nikoncameasy.camera.Previews
import com.mannuluss.nikoncameasy.log.AppLog
import com.mannuluss.nikoncameasy.ptp.CameraObject
import com.mannuluss.nikoncameasy.service.DlState
import com.mannuluss.nikoncameasy.service.DownloadQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

data class LocalMedia(
    val id: Long,
    val uri: Uri,
    val name: String,
    val mime: String,
    val dateMillis: Long,
    val sizeBytes: Long,
    val isVideo: Boolean,
)

/** Photos and videos this app saved on the phone (MediaStore folder "NikonD5600/"). */
class LocalLibrary(ctx: Context) {
    private val resolver = ctx.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var refreshJob: Job? = null

    private val _items = MutableStateFlow<List<LocalMedia>>(emptyList())
    val items: StateFlow<List<LocalMedia>> = _items
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded

    private val thumbs = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val fulls = object : LruCache<String, Bitmap>(40 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    init {
        // Refresh whenever a download finishes.
        scope.launch {
            var last = 0
            DownloadQueue.items.collect { l ->
                val n = l.count { it.state is DlState.Done }
                if (n > last) refresh()
                last = n
            }
        }
    }

    @Synchronized
    fun refresh() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            try {
                _items.value = query()
                _loaded.value = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e("Biblioteca", "No se pudo leer la galería local", e)
            }
        }
    }

    private fun query(): List<LocalMedia> {
        val out = ArrayList<LocalMedia>()
        for (video in listOf(false, true)) {
            val collection = if (video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val proj = arrayOf(
                MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE,
            )
            val sel = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.IS_PENDING} = 0"
            resolver.query(collection, proj, sel, arrayOf("%NikonD5600/"), null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val taken = c.getLong(3)
                    out += LocalMedia(
                        id = id,
                        uri = ContentUris.withAppendedId(collection, id),
                        name = c.getString(1) ?: "",
                        mime = c.getString(2) ?: if (video) "video/*" else "image/*",
                        dateMillis = if (taken > 0) taken else c.getLong(4) * 1000,
                        sizeBytes = c.getLong(5),
                        isVideo = video,
                    )
                }
            }
        }
        out.sortByDescending { it.dateMillis }
        return out
    }

    suspend fun thumbnail(m: LocalMedia, sizePx: Int): Bitmap? {
        val key = "${m.uri}#$sizePx"
        thumbs.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            val bmp = try {
                resolver.loadThumbnail(m.uri, Size(sizePx, sizePx), null)
            } catch (_: Exception) {
                embeddedThumb(m)
            }
            if (bmp != null) thumbs.put(key, bmp)
            bmp
        }
    }

    suspend fun full(m: LocalMedia): Bitmap? {
        val key = m.uri.toString()
        fulls.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            val bmp = if (m.isVideo) frame(m) else decodeImage(m)
            if (bmp != null) fulls.put(key, bmp)
            bmp
        }
    }

    suspend fun metadata(m: LocalMedia): PhotoMeta = withContext(Dispatchers.IO) {
        val header = try {
            resolver.openInputStream(m.uri)?.use { s ->
                val buf = ByteArray(2 * 1024 * 1024)
                var n = 0
                while (n < buf.size) {
                    val r = s.read(buf, n, buf.size - n)
                    if (r < 0) break
                    n += r
                }
                buf.copyOf(n)
            }
        } catch (_: Exception) {
            null
        }
        // The parser only needs name and size from the object.
        MetaParser.parse(CameraObject(0, 0, 0, m.sizeBytes, m.name, "", 0L), header)
    }

    private fun decodeImage(m: LocalMedia): Bitmap? {
        try {
            Previews.decode(2048) { resolver.openInputStream(m.uri) ?: throw IOException("Sin acceso a ${m.name}") }
                ?.let { return it }
        } catch (_: Exception) {
        }
        // RAW (NEF): let the platform decoder try, then fall back to the embedded preview.
        try {
            val src = ImageDecoder.createSource(resolver, m.uri)
            return ImageDecoder.decodeBitmap(src) { dec, info, _ ->
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val side = maxOf(info.size.width, info.size.height)
                if (side > 2048) dec.setTargetSampleSize((side + 2047) / 2048)
            }
        } catch (_: Exception) {
        }
        return embeddedThumb(m) ?: frame(m)
    }

    private fun embeddedThumb(m: LocalMedia): Bitmap? = try {
        resolver.openInputStream(m.uri)?.use { ExifInterface(it).thumbnailBitmap }
    } catch (_: Exception) {
        null
    }

    private fun frame(m: LocalMedia): Bitmap? = try {
        resolver.loadThumbnail(m.uri, Size(1280, 1280), null)
    } catch (_: Exception) {
        null
    }
}
