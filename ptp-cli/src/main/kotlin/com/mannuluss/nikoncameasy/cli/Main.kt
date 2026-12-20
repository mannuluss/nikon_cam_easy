package com.mannuluss.nikoncameasy.cli

import com.mannuluss.nikoncameasy.ptp.CameraObject
import com.mannuluss.nikoncameasy.ptp.MediaKind
import com.mannuluss.nikoncameasy.ptp.PtpIpClient
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream

private var peakHeap = 0L

private fun sampleHeap() {
    val rt = Runtime.getRuntime()
    val used = rt.totalMemory() - rt.freeMemory()
    if (used > peakHeap) peakHeap = used
}

fun main(args: Array<String>) = runBlocking {
    val host = args.getOrElse(0) { "127.0.0.1" }
    val port = args.getOrElse(1) { "15740" }.toInt()
    val outDir = File(args.getOrElse(2) { "tools/out" }).apply { mkdirs() }

    val client = PtpIpClient(host = host, port = port, clientName = "NikonCamEasy-CLI", log = { println("  [ptp] $it") })
    val evJob = launch { client.events.collect { println(">>> EVENTO: $it") } }
    try {
        val di = client.connect()
        println("DeviceInfo: ${di.manufacturer} ${di.model} v${di.deviceVersion} sn=${di.serialNumber}")
        println("  ops=${di.operationsSupported.sorted().joinToString { "0x%04X".format(it) }}")
        println("Batería: ${client.getBatteryLevel()}%")
        val objs = client.listObjects { d, t -> if (d == t) println("  info $d/$t") }
        println("Objetos (${objs.size}):")
        objs.forEach { println("  0x%X  %-14s %10d  %s  %s".format(it.handle, it.fileName, it.sizeBytes, it.captureDate, it.kind)) }

        objs.firstOrNull()?.let {
            val thumb = client.getThumbnail(it.handle)
            File(outDir, "thumb_${it.fileName}.jpg").writeBytes(thumb)
            println("Miniatura de ${it.fileName}: ${thumb.size} bytes")
        }

        // Header read (EXIF/XMP) without downloading the whole file — same as the app's rating scan.
        objs.take(4).forEach {
            val head = client.readPartial(it.handle, 0, 128 * 1024)
            val r = Regex("""xmp:Rating\s*=\s*["'](-?\d+)["']""").find(String(head, Charsets.ISO_8859_1))?.groupValues?.get(1)
            println("Cabecera ${it.fileName}: ${head.size} bytes, rating=$r")
        }

        val targets = listOfNotNull(objs.firstOrNull { it.kind == MediaKind.JPEG }, objs.firstOrNull { it.kind == MediaKind.RAW })
        for (o in targets) download(client, o, outDir)
        client.ping()
        println("Ping OK. Heap máximo usado: %.1f MB (max JVM %.0f MB)".format(peakHeap / 1e6, Runtime.getRuntime().maxMemory() / 1e6))
    } catch (e: Exception) {
        println("ERROR: ${e.javaClass.simpleName}: ${e.message}")
    } finally {
        client.close()
        evJob.cancel()
    }
}

private suspend fun download(client: PtpIpClient, o: CameraObject, outDir: File) {
    val f = File(outDir, o.fileName)
    val t0 = System.nanoTime()
    var lastPct = -1
    BufferedOutputStream(FileOutputStream(f), 64 * 1024).use { out ->
        client.downloadObject(o, out, onProgress = { d, t ->
            sampleHeap()
            val pct = (d * 100 / t).toInt()
            if (pct / 25 != lastPct / 25) { lastPct = pct; println("  ${o.fileName}: $pct%") }
        })
    }
    val secs = (System.nanoTime() - t0) / 1e9
    val ok = f.length() == o.sizeBytes
    println("Descargado ${f.path}: ${f.length()} bytes (esperado ${o.sizeBytes}) ${if (ok) "OK" else "MISMATCH"} — %.2f MB/s".format(o.sizeBytes / 1e6 / secs))
}
