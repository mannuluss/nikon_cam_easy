package com.mannuluss.nikoncameasy.ptp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory

/**
 * PTP/IP client for Nikon cameras (tested against a D5600 / tools/mock_camera.py).
 * One transaction at a time on the command channel; events arrive on [events].
 */
class PtpIpClient(
    private val host: String = "192.168.1.1",
    private val port: Int = 15740,
    private val clientName: String = "NikonCamEasy",
    private val socketFactory: SocketFactory = SocketFactory.getDefault(),
    private val log: (String) -> Unit = {},
) : Closeable {

    private val _events = MutableSharedFlow<PtpEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<PtpEvent> = _events.asSharedFlow()

    @Volatile private var connected = false
    val isConnected: Boolean get() = connected

    private val guid: ByteArray = UUID.randomUUID().let { u ->
        PacketBuilder(16).u64(u.mostSignificantBits).u64(u.leastSignificantBits).toByteArray()
    }
    private val mutex = Mutex()
    private val tid = AtomicInteger(0)
    private val closing = AtomicBoolean(false)
    private val lostEmitted = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var cmd: PtpIpChannel? = null
    @Volatile private var evt: PtpIpChannel? = null
    @Volatile private var sessionOpen = false
    private var deviceInfo: DeviceInfo? = null

    // ---------------------------------------------------------------- public API

    /** TCP cmd channel + InitCommandRequest/Ack, event channel + InitEventRequest/Ack, GetDeviceInfo, OpenSession(1). */
    suspend fun connect(): DeviceInfo = io {
        log("Conectando a $host:$port …")
        closing.set(false)
        lostEmitted.set(false)
        tid.set(0)
        val cmdCh = PtpIpChannel(openSocket(CMD_TIMEOUT_MS))
        cmd = cmdCh
        try {
            // InitCommandRequest
            val req = PacketBuilder().bytes(guid).utf16z(clientName).u32(PROTOCOL_VERSION).toByteArray()
            cmdCh.send(PacketTypes.INIT_COMMAND_REQUEST, req)
            log("→ InitCommandRequest (nombre=\"$clientName\")")
            val h = cmdCh.readHeader()
            val body = cmdCh.readBytes(h.payloadLength.toInt())
            val connNumber = when (h.type) {
                PacketTypes.INIT_COMMAND_ACK -> {
                    val r = PtpReader(body)
                    val conn = r.u32()
                    r.skip(16)
                    val camName = r.utf16z()
                    val ver = if (r.remaining >= 4) r.u32() else 0
                    log("← InitCommandAck conexión=$conn cámara=\"$camName\" versión=0x%08X".format(ver))
                    conn
                }
                PacketTypes.INIT_FAIL -> {
                    val reason = if (body.size >= 4) PtpReader(body).u32() else -1
                    throw IOException("La cámara rechazó la conexión (InitFail, motivo=0x%X). ¿Está la cámara en modo de emparejamiento / conectada a otro dispositivo?".format(reason))
                }
                else -> throw IOException("Respuesta inesperada al handshake: tipo ${h.type}")
            }

            // Event channel
            val evtCh = PtpIpChannel(openSocket(EVENT_TIMEOUT_MS))
            evt = evtCh
            evtCh.send(PacketTypes.INIT_EVENT_REQUEST, PacketBuilder().u32(connNumber).toByteArray())
            log("→ InitEventRequest conexión=$connNumber")
            val eh = evtCh.readHeader()
            val ebody = evtCh.readBytes(eh.payloadLength.toInt())
            when (eh.type) {
                PacketTypes.INIT_EVENT_ACK -> log("← InitEventAck")
                PacketTypes.INIT_FAIL -> {
                    val reason = if (ebody.size >= 4) PtpReader(ebody).u32() else -1
                    throw IOException("La cámara rechazó el canal de eventos (InitFail, motivo=0x%X)".format(reason))
                }
                else -> throw IOException("Respuesta inesperada en canal de eventos: tipo ${eh.type}")
            }
            connected = true
            startEventLoop(evtCh)

            mutex.withLock {
                val di = Datasets.parseDeviceInfo(transactIn(OpCodes.GET_DEVICE_INFO))
                deviceInfo = di
                log("Cámara: ${di.manufacturer} ${di.model} fw=${di.deviceVersion} sn=${di.serialNumber} (${di.operationsSupported.size} operaciones)")
                try {
                    transact(OpCodes.OPEN_SESSION, intArrayOf(1))
                } catch (e: PtpResponseException) {
                    if (e.responseCode != ResponseCodes.SESSION_ALREADY_OPEN) throw e
                    log("Sesión ya estaba abierta, continúo")
                }
                sessionOpen = true
                log("Sesión abierta ✓")
                di
            }
        } catch (e: Exception) {
            log("Error al conectar: ${e.message}")
            closing.set(true)
            closeSockets()
            connected = false
            throw e
        }
    }

    suspend fun getStorageIds(): List<Int> = locked {
        Datasets.parseU32Array(transactIn(OpCodes.GET_STORAGE_IDS))
    }

    /**
     * Fast listing: handles of all files, newest first, WITHOUT fetching each file's ObjectInfo.
     * Walks the folder tree; only non-DCF folders (root, DCIM) get their children inspected.
     * DCF image folders (e.g. "100D5600") contain only files, so their handles are taken as-is.
     * Order: DCF folders by name desc, handles desc inside each (Nikon handles grow with time).
     */
    suspend fun listHandles(): List<Int> = locked {
        val t0 = System.currentTimeMillis()
        val storages = Datasets.parseU32Array(transactIn(OpCodes.GET_STORAGE_IDS))
        log("Almacenamientos: ${storages.joinToString { "0x%08X".format(it) }}")
        val dcfFolders = ArrayList<Pair<String, List<Int>>>()
        val looseFiles = ArrayList<Int>()
        val seen = HashSet<Int>()
        fun handlesIn(sid: Int, parent: Int): List<Int> =
            Datasets.parseU32Array(transactIn(OpCodes.GET_OBJECT_HANDLES, intArrayOf(sid, 0, parent)))
        for (sid in storages) {
            val pending = ArrayDeque<Int>()
            pending += -1 // 0xFFFFFFFF = root
            while (pending.isNotEmpty()) {
                val parent = pending.removeFirst()
                val hs = try {
                    handlesIn(sid, parent)
                } catch (e: PtpResponseException) {
                    log("GetObjectHandles falló en 0x%08X/0x%08X: %s".format(sid, parent, e.message))
                    continue
                }
                for (h in hs) {
                    if (!seen.add(h)) continue
                    val info = Datasets.parseObjectInfo(transactIn(OpCodes.GET_OBJECT_INFO, intArrayOf(h), quiet = true))
                    if (info.format != OpCodes.FORMAT_ASSOCIATION) {
                        looseFiles += h
                    } else if (DCF_FOLDER.matches(info.fileName)) {
                        val files = try {
                            handlesIn(sid, h).filter { seen.add(it) }
                        } catch (e: PtpResponseException) {
                            log("No pude listar ${info.fileName}: ${e.message}"); emptyList()
                        }
                        log("Carpeta ${info.fileName}: ${files.size} archivos")
                        dcfFolders += info.fileName to files
                    } else {
                        log("Carpeta ${info.fileName} (0x%08X)".format(h))
                        pending += h
                    }
                }
            }
        }
        val result = ArrayList<Int>()
        dcfFolders.sortedByDescending { it.first }.forEach { (_, hs) -> result += hs.sortedDescending() }
        result += looseFiles.sortedDescending()
        log("Listado rápido: ${result.size} archivos en ${System.currentTimeMillis() - t0} ms")
        result
    }

    /** All files with full info (slow on big cards: one GetObjectInfo per file). Newest first. */
    suspend fun listObjects(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<CameraObject> {
        val handles = listHandles()
        val result = ArrayList<CameraObject>(handles.size)
        handles.forEachIndexed { i, h ->
            result += getObjectInfo(h)
            onProgress(i + 1, handles.size)
        }
        result.sortWith(compareByDescending<CameraObject> { it.captureDate }.thenByDescending { it.handle })
        return result
    }

    suspend fun getObjectInfo(handle: Int): CameraObject = locked {
        toCameraObject(handle, Datasets.parseObjectInfo(transactIn(OpCodes.GET_OBJECT_INFO, intArrayOf(handle), quiet = true)))
    }

    suspend fun getThumbnail(handle: Int): ByteArray = locked {
        transactIn(OpCodes.GET_THUMB, intArrayOf(handle), quiet = true)
    }

    /**
     * First bytes of a file (GetPartialObject), e.g. to read EXIF/XMP headers without downloading
     * the whole file. Returns at most [maxBytes]. Throws PtpResponseException if unsupported.
     */
    suspend fun readPartial(handle: Int, offset: Long = 0, maxBytes: Int = 128 * 1024): ByteArray = locked {
        transactIn(OpCodes.GET_PARTIAL_OBJECT, intArrayOf(handle, offset.toInt(), maxBytes), quiet = true)
    }

    /** Nikon large preview JPEG (GetLargeThumb 0x90C4), much sharper than GetThumb. Null if unsupported/refused. */
    suspend fun getLargeThumbnail(handle: Int): ByteArray? = locked {
        if (deviceInfo?.operationsSupported?.contains(OpCodes.NIKON_GET_LARGE_THUMB) != true) return@locked null
        try {
            transactIn(OpCodes.NIKON_GET_LARGE_THUMB, intArrayOf(handle), quiet = true)
        } catch (e: PtpResponseException) {
            log("GetLargeThumb no disponible para 0x%X: %s".format(handle, e.message))
            null
        }
    }

    /** Streams the file into [out] with a fixed buffer; never holds the whole file in memory. */
    suspend fun downloadObject(
        obj: CameraObject,
        out: OutputStream,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): Unit = locked {
        val total = obj.sizeBytes
        val usePartial = deviceInfo?.operationsSupported?.contains(OpCodes.GET_PARTIAL_OBJECT) == true &&
            total <= 0xFFFFFFFFL
        log("Descargando ${obj.fileName} (${total} bytes) con ${if (usePartial) "GetPartialObject" else "GetObject"}")
        val start = System.nanoTime()
        var done = 0L
        val buffer = ByteArray(STREAM_BUFFER)
        try {
            if (usePartial) {
                while (done < total) {
                    if (isCancelled()) throw TransferCancelledException()
                    val want = minOf(CHUNK_SIZE.toLong(), total - done).toInt()
                    var got = 0L
                    transact(OpCodes.GET_PARTIAL_OBJECT, intArrayOf(obj.handle, done.toInt(), want), quiet = true) { ch, len ->
                        // Stream this chunk; if cancelled mid-chunk, drain rest so the channel stays in sync.
                        var left = len
                        while (left > 0) {
                            if (isCancelled()) { ch.skip(left); got += left; left = 0; break }
                            val r = ch.readSome(buffer, minOf(left, buffer.size.toLong()).toInt())
                            out.write(buffer, 0, r)
                            left -= r; got += r
                            onProgress(done + got, total)
                        }
                    }
                    if (isCancelled()) throw TransferCancelledException()
                    if (got == 0L) throw IOException("La cámara devolvió 0 bytes en offset $done de $total")
                    done += got
                }
            } else {
                transact(OpCodes.GET_OBJECT, intArrayOf(obj.handle), quiet = true) { ch, len ->
                    var left = len
                    while (left > 0) {
                        if (isCancelled()) {
                            log("Cancelado a mitad de GetObject: cierro conexión (no se puede resincronizar)")
                            connectionLost("Descarga cancelada a mitad de GetObject")
                            throw TransferCancelledException()
                        }
                        val r = ch.readSome(buffer, minOf(left, buffer.size.toLong()).toInt())
                        out.write(buffer, 0, r)
                        left -= r; done += r
                        onProgress(done, total)
                    }
                }
            }
        } catch (e: PtpResponseException) {
            if (e.responseCode == ResponseCodes.ACCESS_DENIED) {
                log("⚠ AccessDenied (0x200F) al descargar ${obj.fileName}. Peculiaridad Nikon: puede requerir AdvancedTransfer (0x9010) o cambiar la opción de envío en la cámara.")
            }
            throw e
        }
        out.flush()
        if (done != total) throw IOException("Tamaño descargado $done ≠ esperado $total para ${obj.fileName}")
        val secs = (System.nanoTime() - start) / 1e9
        log("✓ ${obj.fileName} descargado: %.1f MB en %.1f s (%.2f MB/s)".format(total / 1e6, secs, total / 1e6 / secs.coerceAtLeast(1e-6)))
    }

    /** GetDevicePropValue 0x1015 on prop 0x5001 (u8); null if unsupported/fails. */
    suspend fun getBatteryLevel(): Int? = try {
        locked {
            val d = transactIn(OpCodes.GET_DEVICE_PROP_VALUE, intArrayOf(OpCodes.PROP_BATTERY_LEVEL))
            if (d.isEmpty()) null else d[0].toInt() and 0xFF
        }
    } catch (e: PtpResponseException) {
        log("Batería no disponible: ${e.message}")
        null
    } catch (e: IOException) {
        log("Batería no disponible: ${e.message}")
        null
    }

    /** Cheap keep-alive request. */
    suspend fun ping() {
        locked { transactIn(OpCodes.GET_STORAGE_IDS, quiet = true) }
    }

    /** Best-effort CloseSession, close both sockets, emit nothing. */
    override fun close() {
        if (!closing.compareAndSet(false, true)) return
        val wasConnected = connected
        connected = false
        if (wasConnected && sessionOpen && mutex.tryLock()) {
            try {
                cmd?.socket?.soTimeout = 2000
                transact(OpCodes.CLOSE_SESSION)
            } catch (e: Exception) {
                log("CloseSession falló (ignorado): ${e.message}")
            } finally {
                mutex.unlock()
            }
        }
        sessionOpen = false
        closeSockets()
        scope.cancel()
        log("Conexión cerrada")
    }

    // ---------------------------------------------------------------- internals

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    private suspend fun <T> locked(block: () -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!connected) throw IOException("No conectado a la cámara")
            try {
                block()
            } catch (e: IOException) {
                connectionLost(e.message ?: e.javaClass.simpleName)
                throw e
            }
        }
    }

    private fun openSocket(timeoutMs: Int): Socket {
        val s = socketFactory.createSocket()
        s.tcpNoDelay = true
        s.soTimeout = timeoutMs
        s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        return s
    }

    private fun toCameraObject(handle: Int, i: Datasets.ObjectInfo) = CameraObject(
        handle = handle,
        storageId = i.storageId,
        formatCode = i.format,
        sizeBytes = i.compressedSize,
        fileName = i.fileName,
        captureDate = i.captureDate,
        thumbSizeBytes = i.thumbSize,
    )

    /** Transaction with data-in phase, collecting payload into memory (small datasets only). */
    private fun transactIn(op: Int, params: IntArray = IntArray(0), quiet: Boolean = false): ByteArray {
        val bos = ByteArrayOutputStream()
        val tmp = ByteArray(32 * 1024)
        transact(op, params, quiet = quiet) { ch, len ->
            var left = len
            while (left > 0) {
                val r = ch.readSome(tmp, minOf(left, tmp.size.toLong()).toInt())
                bos.write(tmp, 0, r); left -= r
            }
        }
        return bos.toByteArray()
    }

    /**
     * Sends an OperationRequest and reads until OperationResponse.
     * [onData] is called for each Data/EndData payload with the channel positioned at its start;
     * it must consume exactly `len` bytes. Must be called with [mutex] held.
     */
    private fun transact(
        op: Int,
        params: IntArray = IntArray(0),
        quiet: Boolean = false,
        onData: ((PtpIpChannel, Long) -> Unit)? = null,
    ): IntArray {
        val ch = cmd ?: throw IOException("No conectado")
        val t = tid.incrementAndGet()
        val b = PacketBuilder(32).u32(1).u16(op).u32(t)
        params.take(5).forEach { b.u32(it) }
        ch.send(PacketTypes.OPERATION_REQUEST, b.toByteArray())
        if (!quiet) log("→ ${OpCodes.name(op)} tid=$t" + if (params.isNotEmpty()) " params=${params.joinToString { "0x%X".format(it) }}" else "")

        while (true) {
            val h = ch.readHeader()
            when (h.type) {
                PacketTypes.START_DATA -> {
                    ch.readBytes(4) // tid
                    ch.readBytes(8) // total length
                    ch.skip(h.payloadLength - 12)
                }
                PacketTypes.DATA, PacketTypes.END_DATA -> {
                    ch.readBytes(4) // tid
                    val len = h.payloadLength - 4
                    if (onData != null) onData(ch, len) else ch.skip(len)
                }
                PacketTypes.OPERATION_RESPONSE -> {
                    val body = ch.readBytes(h.payloadLength.toInt())
                    val r = PtpReader(body)
                    val code = r.u16()
                    r.u32() // tid
                    val rp = IntArray(r.remaining / 4) { r.u32() }
                    if (code != ResponseCodes.OK) {
                        log("← 0x%04X %s (%s)".format(code, ResponseCodes.name(code), OpCodes.name(op)))
                        throw PtpResponseException(op, code)
                    }
                    if (!quiet) log("← 0x2001 OK")
                    return rp
                }
                PacketTypes.PROBE_REQUEST -> {
                    ch.skip(h.payloadLength)
                    ch.send(PacketTypes.PROBE_RESPONSE, ByteArray(0))
                }
                else -> {
                    log("Paquete inesperado tipo ${h.type} en canal de comandos (ignorado)")
                    ch.skip(h.payloadLength)
                }
            }
        }
    }

    private fun startEventLoop(ch: PtpIpChannel) {
        scope.launch {
            try {
                while (true) {
                    val h = try {
                        ch.readHeader()
                    } catch (_: SocketTimeoutException) {
                        continue // camera silent — normal
                    }
                    val body = ch.readBytes(h.payloadLength.toInt())
                    when (h.type) {
                        PacketTypes.EVENT -> {
                            val r = PtpReader(body)
                            val code = r.u16()
                            r.u32() // tid
                            val params = List(r.remaining / 4) { r.u32() }
                            val ev = when (code) {
                                OpCodes.EVENT_OBJECT_ADDED -> PtpEvent.ObjectAdded(params.firstOrNull() ?: 0)
                                OpCodes.EVENT_OBJECT_REMOVED -> PtpEvent.ObjectRemoved(params.firstOrNull() ?: 0)
                                OpCodes.EVENT_STORAGE_INFO_CHANGED, OpCodes.EVENT_STORE_FULL,
                                OpCodes.EVENT_STORE_ADDED, OpCodes.EVENT_STORE_REMOVED -> PtpEvent.StorageChanged
                                else -> PtpEvent.Other(code, params)
                            }
                            log("Evento: $ev")
                            _events.tryEmit(ev)
                        }
                        PacketTypes.PROBE_REQUEST -> ch.send(PacketTypes.PROBE_RESPONSE, ByteArray(0))
                        PacketTypes.PROBE_RESPONSE -> {}
                        else -> log("Paquete tipo ${h.type} en canal de eventos (ignorado)")
                    }
                }
            } catch (e: Exception) {
                if (!closing.get()) connectionLost("Canal de eventos: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun connectionLost(reason: String) {
        connected = false
        if (closing.get()) return
        if (lostEmitted.compareAndSet(false, true)) {
            log("✗ Conexión perdida: $reason")
            _events.tryEmit(PtpEvent.ConnectionLost(reason))
        }
        closeSockets()
    }

    private fun closeSockets() {
        cmd?.close(); evt?.close()
        cmd = null; evt = null
    }

    private companion object {
        const val PROTOCOL_VERSION = 0x00010000
        const val CONNECT_TIMEOUT_MS = 5000
        const val CMD_TIMEOUT_MS = 15000
        const val EVENT_TIMEOUT_MS = 30000
        const val CHUNK_SIZE = 1024 * 1024
        const val STREAM_BUFFER = 128 * 1024
        /** DCF directory name: 3 digits + 5 chars, e.g. 100D5600, 101NIKON. */
        val DCF_FOLDER = Regex("^[1-9][0-9]{2}[0-9A-Za-z_]{5}$")
    }
}
