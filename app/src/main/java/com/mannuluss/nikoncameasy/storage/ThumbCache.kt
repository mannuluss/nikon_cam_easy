package com.mannuluss.nikoncameasy.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

class ThumbCache(ctx: Context) {
    private val dir = File(ctx.cacheDir, "thumbs").apply { mkdirs() }
    private val maxDiskBytes = 100L * 1024 * 1024
    private var puts = 0

    private val mem = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private fun fileFor(key: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
        return File(dir, h.joinToString("") { "%02x".format(it) })
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 640) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    suspend fun get(key: String): Bitmap? {
        mem.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            val f = fileFor(key)
            if (!f.exists()) return@withContext null
            val bmp = decode(f.readBytes()) ?: return@withContext null
            f.setLastModified(System.currentTimeMillis())
            mem.put(key, bmp)
            bmp
        }
    }

    suspend fun put(key: String, bytes: ByteArray): Bitmap? = withContext(Dispatchers.IO) {
        val bmp = decode(bytes) ?: return@withContext null
        fileFor(key).writeBytes(bytes)
        mem.put(key, bmp)
        if (++puts % 50 == 0) trim()
        bmp
    }

    private fun trim() {
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= maxDiskBytes) break
            total -= f.length()
            f.delete()
        }
    }

    suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) { dir.listFiles()?.sumOf { it.length() } ?: 0L }

    suspend fun clear() = withContext(Dispatchers.IO) {
        mem.evictAll()
        dir.listFiles()?.forEach { it.delete() }
    }
}
