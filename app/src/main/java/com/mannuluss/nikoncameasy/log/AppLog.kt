package com.mannuluss.nikoncameasy.log

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

data class LogEntry(val time: Long, val level: Char, val tag: String, val message: String) {
    fun format(): String =
        "${SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(time))} $level/$tag: $message"
}

/** App-wide logger: memory (last 2000) + file in filesDir/logs (rotated at ~1 MB). */
object AppLog {
    private const val MAX_ENTRIES = 2000
    private const val MAX_FILE_BYTES = 1_000_000L

    private val lock = Any()
    private var file: File? = null
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "applog").apply { isDaemon = true } }
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries

    fun init(filesDir: File) {
        val dir = File(filesDir, "logs").apply { mkdirs() }
        val f = File(dir, "app.log")
        file = f
        try {
            val old = File(dir, "app.log.1")
            val lines = (if (old.exists()) old.readLines() else emptyList()) +
                (if (f.exists()) f.readLines() else emptyList())
            val loaded = lines.takeLast(MAX_ENTRIES).mapNotNull { parse(it) }
            _entries.update { loaded + it }
        } catch (e: Exception) {
            Log.e("AppLog", "No se pudo cargar el log", e)
        }
    }

    fun i(tag: String, msg: String) {
        Log.d(tag, msg)
        add('I', tag, msg)
    }

    fun e(tag: String, msg: String, t: Throwable? = null) {
        Log.e(tag, msg, t)
        val full = if (t == null) msg else msg + "\n" + Log.getStackTraceString(t).trim()
        add('E', tag, full)
    }

    fun clear() {
        _entries.value = emptyList()
        io.execute {
            synchronized(lock) {
                file?.let { f ->
                    f.delete()
                    File(f.parentFile, "app.log.1").delete()
                }
            }
        }
    }

    private fun add(level: Char, tag: String, msg: String) {
        val entry = LogEntry(System.currentTimeMillis(), level, tag, msg)
        _entries.update { (it + entry).takeLast(MAX_ENTRIES) }
        io.execute {
            synchronized(lock) {
                val f = file ?: return@execute
                try {
                    f.appendText("${entry.time}\t$level\t$tag\t${msg.replace("\n", "\\n")}\n")
                    if (f.length() > MAX_FILE_BYTES) {
                        val old = File(f.parentFile, "app.log.1")
                        old.delete()
                        f.renameTo(old)
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun parse(line: String): LogEntry? {
        val p = line.split("\t", limit = 4)
        if (p.size < 4) return null
        val t = p[0].toLongOrNull() ?: return null
        return LogEntry(t, p[1].firstOrNull() ?: 'I', p[2], p[3].replace("\\n", "\n"))
    }
}
