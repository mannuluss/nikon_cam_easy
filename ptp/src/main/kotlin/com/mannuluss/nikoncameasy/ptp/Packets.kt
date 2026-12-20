package com.mannuluss.nikoncameasy.ptp

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Little-endian builder for PTP/IP packets and PTP payloads. */
class PacketBuilder(capacity: Int = 64) {
    private var buf = ByteBuffer.allocate(capacity).order(ByteOrder.LITTLE_ENDIAN)

    private fun ensure(n: Int) {
        if (buf.remaining() < n) {
            val nb = ByteBuffer.allocate(maxOf(buf.capacity() * 2, buf.position() + n)).order(ByteOrder.LITTLE_ENDIAN)
            buf.flip(); nb.put(buf); buf = nb
        }
    }

    fun u8(v: Int) = apply { ensure(1); buf.put(v.toByte()) }
    fun u16(v: Int) = apply { ensure(2); buf.putShort(v.toShort()) }
    fun u32(v: Int) = apply { ensure(4); buf.putInt(v) }
    fun u64(v: Long) = apply { ensure(8); buf.putLong(v) }
    fun bytes(b: ByteArray) = apply { ensure(b.size); buf.put(b) }

    /** UTF-16LE null-terminated (PTP/IP friendly name, not a PTP string). */
    fun utf16z(s: String) = apply { bytes(s.toByteArray(Charsets.UTF_16LE)); u16(0) }

    fun toByteArray(): ByteArray = buf.array().copyOf(buf.position())

    companion object {
        /** Wraps payload into a PTP/IP packet: length u32 + type u32 + payload. */
        fun packet(type: Int, payload: ByteArray): ByteArray =
            PacketBuilder(8 + payload.size).u32(8 + payload.size).u32(type).bytes(payload).toByteArray()
    }
}

/** Little-endian sequential reader over a byte array (for PTP datasets and small packets). */
class PtpReader(private val data: ByteArray, start: Int = 0) {
    var pos = start
        private set

    val remaining: Int get() = data.size - pos

    private fun need(n: Int) {
        if (pos + n > data.size) throw IOException("Dataset truncado (pos=$pos, necesita $n, tamaño=${data.size})")
    }

    fun u8(): Int { need(1); return data[pos++].toInt() and 0xFF }
    fun u16(): Int { need(2); val v = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8); pos += 2; return v }
    fun u32(): Int { need(4); val v = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.LITTLE_ENDIAN).int; pos += 4; return v }
    fun u32L(): Long = u32().toLong() and 0xFFFFFFFFL
    fun u64(): Long { need(8); val v = ByteBuffer.wrap(data, pos, 8).order(ByteOrder.LITTLE_ENDIAN).long; pos += 8; return v }
    fun bytes(n: Int): ByteArray { need(n); val b = data.copyOfRange(pos, pos + n); pos += n; return b }
    fun skip(n: Int) { need(n); pos += n }

    /** PTP string: u8 number of chars (incl. null), then UTF-16LE. */
    fun ptpString(): String {
        val n = u8()
        if (n == 0) return ""
        need(n * 2)
        val s = String(data, pos, n * 2, Charsets.UTF_16LE)
        pos += n * 2
        return s.trimEnd('\u0000')
    }

    /** UTF-16LE null-terminated string (PTP/IP InitCommandAck friendly name). */
    fun utf16z(): String {
        val sb = StringBuilder()
        while (remaining >= 2) {
            val c = u16()
            if (c == 0) break
            sb.append(c.toChar())
        }
        return sb.toString()
    }

    fun u16Array(): List<Int> { val n = u32(); return List(n) { u16() } }
    fun u32Array(): List<Int> { val n = u32(); return List(n) { u32() } }
}

/** One TCP connection (command or event channel) speaking PTP/IP framing. */
class PtpIpChannel(val socket: Socket) {
    private val input: InputStream = BufferedInputStream(socket.getInputStream(), 256 * 1024)
    private val output: OutputStream = BufferedOutputStream(socket.getOutputStream(), 8 * 1024)
    private val header = ByteArray(8)

    data class Header(val length: Long, val type: Int) {
        val payloadLength: Long get() = length - 8
    }

    @Synchronized
    fun send(type: Int, payload: ByteArray) {
        output.write(PacketBuilder.packet(type, payload))
        output.flush()
    }

    fun readHeader(): Header {
        readFully(header, 0, 8)
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val len = bb.int.toLong() and 0xFFFFFFFFL
        val type = bb.int
        if (len < 8) throw IOException("Paquete PTP/IP inválido (longitud=$len, tipo=$type)")
        return Header(len, type)
    }

    fun readBytes(n: Int): ByteArray {
        val b = ByteArray(n)
        readFully(b, 0, n)
        return b
    }

    fun readFully(b: ByteArray, off: Int, len: Int) {
        var o = off
        var left = len
        while (left > 0) {
            val r = input.read(b, o, left)
            if (r < 0) throw EOFException("La cámara cerró la conexión")
            o += r; left -= r
        }
    }

    /** Reads at most [len] bytes into [b]; returns count (>0) or throws on EOF. */
    fun readSome(b: ByteArray, len: Int): Int {
        val r = input.read(b, 0, len)
        if (r < 0) throw EOFException("La cámara cerró la conexión")
        return r
    }

    fun skip(n: Long) {
        var left = n
        val tmp = ByteArray(minOf(n, 64 * 1024L).toInt().coerceAtLeast(1))
        while (left > 0) {
            val r = readSome(tmp, minOf(left, tmp.size.toLong()).toInt())
            left -= r
        }
    }

    fun close() {
        try { socket.close() } catch (_: Exception) {}
    }
}
