package com.mannuluss.nikoncameasy.camera

import android.content.Context
import androidx.exifinterface.media.ExifInterface
import com.mannuluss.nikoncameasy.ptp.CameraObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale

/** Metadata shown in the preview "Info" panel. [rating]: 0..5 stars (-1 = marked for deletion), null = unknown. */
data class PhotoMeta(val rating: Int?, val fields: List<Pair<String, String>>)

/** Progress of a card-wide rating scan. */
data class ScanProgress(val done: Int, val total: Int)

/** Persistent dedupKey → rating map (plain text file, one "key\trating" per line). */
class RatingStore(ctx: Context) {
    private val file = File(ctx.filesDir, "ratings.tsv")
    private val _ratings = MutableStateFlow(load())
    val ratings: StateFlow<Map<String, Int>> = _ratings

    private fun load(): Map<String, Int> = try {
        if (!file.exists()) emptyMap() else file.readLines().mapNotNull { line ->
            val i = line.lastIndexOf('\t')
            if (i <= 0) null else line.substring(i + 1).toIntOrNull()?.let { line.substring(0, i) to it }
        }.toMap()
    } catch (_: Exception) {
        emptyMap()
    }

    @Synchronized
    fun put(key: String, rating: Int) {
        if (_ratings.value[key] == rating) return
        val existed = key in _ratings.value
        _ratings.update { it + (key to rating) }
        if (existed) rewrite() else file.appendText("$key\t$rating\n")
    }

    @Synchronized
    fun clear() {
        _ratings.value = emptyMap()
        file.delete()
    }

    private fun rewrite() = file.writeText(_ratings.value.entries.joinToString("") { "${it.key}\t${it.value}\n" })
}

/** Parses rating (XMP) and EXIF from the first bytes of a camera file. */
object MetaParser {
    private val XMP_ATTR = Regex("""xmp:Rating\s*=\s*["'](-?\d+)["']""")
    private val XMP_ELEM = Regex("""<xmp:Rating>\s*(-?\d+)\s*</xmp:Rating>""")

    /** Rating from the embedded XMP packet; null if no XMP rating in [bytes]. */
    fun rating(bytes: ByteArray): Int? {
        val text = String(bytes, Charsets.ISO_8859_1)
        val m = XMP_ATTR.find(text) ?: XMP_ELEM.find(text) ?: return null
        return m.groupValues[1].toIntOrNull()?.coerceIn(-1, 5)
    }

    fun hasXmp(bytes: ByteArray): Boolean = String(bytes, Charsets.ISO_8859_1).contains("x:xmpmeta")

    fun parse(obj: CameraObject, header: ByteArray?): PhotoMeta {
        val f = ArrayList<Pair<String, String>>()
        f += "Archivo" to obj.fileName
        f += "Tamaño" to String.format(Locale.getDefault(), "%.1f MB", obj.sizeBytes / 1_000_000.0)
        val rating = header?.let { rating(it) }
        val exif = header?.let {
            try { ExifInterface(ByteArrayInputStream(it)) } catch (_: Exception) { null }
        }
        if (exif != null) {
            fun s(tag: String) = exif.getAttribute(tag)?.trim()?.takeIf { it.isNotEmpty() }
            fun d(tag: String) = exif.getAttributeDouble(tag, -1.0).takeIf { it > 0 }
            listOfNotNull(s(ExifInterface.TAG_MAKE), s(ExifInterface.TAG_MODEL)).joinToString(" ")
                .takeIf { it.isNotBlank() }?.let { f += "Cámara" to it }
            s(ExifInterface.TAG_LENS_MODEL)?.let { f += "Objetivo" to it }
            s(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { f += "Fecha de captura" to it }
            d(ExifInterface.TAG_EXPOSURE_TIME)?.let { t ->
                f += "Velocidad" to if (t >= 1) String.format(Locale.US, "%.1f s", t) else "1/${Math.round(1 / t)} s"
            }
            d(ExifInterface.TAG_F_NUMBER)?.let { f += "Apertura" to String.format(Locale.US, "f/%.1f", it) }
            exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0).takeIf { it > 0 }?.let { f += "ISO" to "$it" }
            d(ExifInterface.TAG_FOCAL_LENGTH)?.let { fl ->
                val eq = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0)
                f += "Distancia focal" to (String.format(Locale.US, "%.0f mm", fl) + if (eq > 0) " (eq. $eq mm)" else "")
            }
            if (exif.hasAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE)) {
                val ev = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, 0.0)
                f += "Compensación" to String.format(Locale.US, "%+.1f EV", ev)
            }
            when (exif.getAttributeInt(ExifInterface.TAG_EXPOSURE_PROGRAM, 0)) {
                1 -> "Manual (M)"; 2 -> "Automático programado (P)"; 3 -> "Prioridad a la apertura (A)"
                4 -> "Prioridad a la obturación (S)"; 5 -> "Creativo"; 6 -> "Acción"; 7 -> "Retrato"; 8 -> "Paisaje"
                else -> null
            }?.let { f += "Modo" to it }
            when (exif.getAttributeInt(ExifInterface.TAG_METERING_MODE, 0)) {
                2 -> "Ponderada central"; 3 -> "Puntual"; 5 -> "Matricial"; 6 -> "Parcial"; else -> null
            }?.let { f += "Medición" to it }
            if (exif.hasAttribute(ExifInterface.TAG_FLASH)) {
                f += "Flash" to if (exif.getAttributeInt(ExifInterface.TAG_FLASH, 0) and 1 == 1) "Disparado" else "No disparado"
            }
            if (exif.hasAttribute(ExifInterface.TAG_WHITE_BALANCE)) {
                f += "Balance de blancos" to if (exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, 0) == 0) "Automático" else "Manual"
            }
            val w = exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, 0)
            val h = exif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, 0)
            if (w > 0 && h > 0) f += "Resolución" to String.format(Locale.US, "%d × %d (%.1f MP)", w, h, w * h / 1e6)
        }
        return PhotoMeta(rating, f)
    }
}
