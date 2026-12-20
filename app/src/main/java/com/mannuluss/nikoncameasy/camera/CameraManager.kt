package com.mannuluss.nikoncameasy.camera

import android.content.Context
import android.graphics.Bitmap
import android.net.Network
import com.mannuluss.nikoncameasy.data.Settings
import com.mannuluss.nikoncameasy.log.AppLog
import com.mannuluss.nikoncameasy.ptp.CameraObject
import com.mannuluss.nikoncameasy.ptp.DeviceInfo
import com.mannuluss.nikoncameasy.ptp.MediaKind
import com.mannuluss.nikoncameasy.ptp.PtpEvent
import com.mannuluss.nikoncameasy.ptp.PtpIpClient
import com.mannuluss.nikoncameasy.storage.ThumbCache
import com.mannuluss.nikoncameasy.wifi.CameraWifi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock

sealed interface ConnState {
    data object Idle : ConnState
    data object SearchingWifi : ConnState
    data object Connecting : ConnState
    data class Connected(val info: DeviceInfo, val battery: Int?) : ConnState
    data class Reconnecting(val attempt: Int) : ConnState
    data class Error(val message: String) : ConnState
}

/** The brain: Wi-Fi + PTP session lifecycle, object list, keep-alive and auto-reconnect. */
class CameraManager(
    ctx: Context,
    private val settings: Settings,
    private val thumbs: ThumbCache,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val wifi = CameraWifi(ctx)
    private val appCtx = ctx.applicationContext
    private val previews = Previews(appCtx)

    private val _state = MutableStateFlow<ConnState>(ConnState.Idle)
    val state: StateFlow<ConnState> = _state

    private val _objects = MutableStateFlow<List<CameraObject>>(emptyList())
    val objects: StateFlow<List<CameraObject>> = _objects

    private val _loading = MutableStateFlow(false)
    /** True while a page of file info is being fetched ("Sincronizando…"). */
    val loadingObjects: StateFlow<Boolean> = _loading

    /** All file handles on the card, newest first (cheap to get; info is fetched per page). */
    @Volatile private var handles: List<Int> = emptyList()
    private val _totalCount = MutableStateFlow(0)
    /** Number of files on the card (known right after connecting). */
    val totalCount: StateFlow<Int> = _totalCount
    private val _hasMore = MutableStateFlow(false)
    /** More pages left to load. */
    val hasMore: StateFlow<Boolean> = _hasMore
    /** How many handles of [handles] have been resolved into [objects] (including skipped OTHER files). */
    @Volatile private var resolved = 0
    private val pageMutex = kotlinx.coroutines.sync.Mutex()

    @Volatile var client: PtpIpClient? = null
        private set
    @Volatile private var network: Network? = null
    @Volatile private var job: Job? = null
    @Volatile private var sessionJob: Job? = null

    /** Set by the download service so keep-alive pings don't compete with a transfer. */
    @Volatile var transferring = false

    init {
        scope.launch {
            wifi.lost.collect {
                network = null
                reportConnectionLost("Wi-Fi de la cámara perdida")
            }
        }
    }

    private fun set(s: ConnState) {
        _state.value = s
        AppLog.i("Camera", "Estado: $s")
    }

    fun wifiEnabled(): Boolean = wifi.isEnabled()

    /**
     * Better preview per settings.previewQuality ("MEDIUM": Nikon large preview; "HIGH": full JPEG,
     * RAW/video fall back to medium). Null if unavailable. Cancel by cancelling the coroutine.
     */
    suspend fun preview(obj: CameraObject, onProgress: (Long, Long) -> Unit = { _, _ -> }): Bitmap? {
        val c = client ?: return null
        val high = settings.previewQuality == "HIGH" && obj.kind == MediaKind.JPEG
        if (high) {
            try {
                return previews.full(c, obj, onProgress)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e("Camera", "Vista previa alta de ${obj.fileName} falló, uso media", e)
            }
        }
        return try {
            previews.medium(c, obj)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e("Camera", "Vista previa de ${obj.fileName} falló", e)
            null
        }
    }

    /** Downloads a video into the cache for in-app playback (only the latest is kept). */
    suspend fun videoForPlayback(obj: CameraObject, onProgress: (Long, Long) -> Unit = { _, _ -> }): java.io.File {
        val c = client ?: throw java.io.IOException("Cámara desconectada")
        return previews.video(c, obj, onProgress)
    }

    fun connect() {
        val s = _state.value
        if (s !is ConnState.Idle && s !is ConnState.Error) return
        job = scope.launch {
            try {
                openSession(null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e("Camera", "Falló la conexión", e)
                fail(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun disconnect() {
        AppLog.i("Camera", "Desconexión solicitada")
        stopRatingScan()
        job?.cancel()
        sessionJob?.cancel()
        closeClient()
        wifi.release()
        network = null
        resetListing(emptyList())
        set(ConnState.Idle)
    }

    private fun fail(msg: String) {
        sessionJob?.cancel()
        closeClient()
        wifi.release()
        network = null
        set(ConnState.Error(msg))
    }

    private fun closeClient() {
        try {
            client?.close()
        } catch (_: Exception) {
        }
        client = null
    }

    private suspend fun openSession(attempt: Int?) {
        var net = network
        if (net == null) {
            if (attempt == null) set(ConnState.SearchingWifi)
            net = wifi.connect(settings.ssid, settings.password)
            network = net
        }
        if (attempt == null) set(ConnState.Connecting)
        closeClient()
        val c = PtpIpClient(socketFactory = net.socketFactory, log = { AppLog.i("PTP", it) })
        val info = try {
            c.connect()
        } catch (e: Throwable) {
            try { c.close() } catch (_: Exception) {}
            throw e
        }
        client = c
        AppLog.i("Camera", "PTP conectado: ${info.manufacturer} ${info.model} (${info.deviceVersion})")
        resetListing(c.listHandles())
        val battery = try { c.getBatteryLevel() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        set(ConnState.Connected(info, battery))
        startSession(c)
        loadMore() // first page in background
    }

    private fun resetListing(hs: List<Int>) {
        handles = hs
        resolved = 0
        _objects.value = emptyList()
        _totalCount.value = hs.size
        _hasMore.value = hs.isNotEmpty()
        AppLog.i("Camera", "${hs.size} archivos en la tarjeta")
    }

    /** Fetch the next page of file info (call when the gallery scrolls near the end). */
    fun loadMore() {
        val c = client ?: return
        if (_loading.value || pageMutex.isLocked || resolved >= handles.size) return
        scope.launch { loadPage(c) }
    }

    /** Loads one page; returns false if there was nothing left or it failed. */
    private suspend fun loadPage(c: PtpIpClient): Boolean = pageMutex.withLock {
        if (resolved >= handles.size) return@withLock false
        _loading.value = true
        try {
            val snapshot = handles
            val from = resolved
            val to = minOf(from + PAGE_SIZE, snapshot.size)
            val page = ArrayList<CameraObject>(to - from)
            for (i in from until to) {
                val o = c.getObjectInfo(snapshot[i])
                if (o.kind != MediaKind.OTHER) page += o
            }
            if (snapshot !== handles) return@withLock true // listing was reset meanwhile
            resolved = to
            _objects.update { it + page }
            _hasMore.value = resolved < snapshot.size
            AppLog.i("Camera", "Página cargada: ${to}/${snapshot.size}")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e("Camera", "No se pudo cargar la página", e)
            false
        } finally {
            _loading.value = false
        }
    }

    // ---------- Metadata & ratings ----------

    private val ratingStore = RatingStore(appCtx)
    /** dedupKey → rating (0..5, -1 = marked for deletion). Persisted across sessions. */
    val ratings: StateFlow<Map<String, Int>> = ratingStore.ratings
    private val metaCache = android.util.LruCache<String, PhotoMeta>(200)
    private val _ratingScan = MutableStateFlow<ScanProgress?>(null)
    /** Non-null while a card-wide rating scan runs. */
    val ratingScan: StateFlow<ScanProgress?> = _ratingScan
    @Volatile private var scanJob: Job? = null
    @Volatile private var loggedXmpProbe = false

    private suspend fun header(c: PtpIpClient, obj: CameraObject): ByteArray =
        c.readPartial(obj.handle, 0, minOf(HEADER_BYTES.toLong(), obj.sizeBytes).toInt())

    /** EXIF + rating for the Info panel (reads only the first ~128 KB of the file). */
    suspend fun metadata(obj: CameraObject): PhotoMeta {
        metaCache.get(obj.dedupKey)?.let { return it }
        val c = client
        val bytes = if (c == null || obj.kind == MediaKind.VIDEO) null else try {
            header(c, obj)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e("Camera", "No se pudieron leer los metadatos de ${obj.fileName}", e)
            null
        }
        val meta = MetaParser.parse(obj, bytes)
        if (bytes != null) {
            ratingStore.put(obj.dedupKey, meta.rating ?: 0)
            metaCache.put(obj.dedupKey, meta)
        }
        return meta.copy(rating = meta.rating ?: ratings.value[obj.dedupKey])
    }

    private suspend fun scanRating(c: PtpIpClient, obj: CameraObject) {
        val bytes = header(c, obj)
        val r = MetaParser.rating(bytes)
        if (!loggedXmpProbe) {
            loggedXmpProbe = true
            AppLog.i("Camera", "Valoración de ${obj.fileName}: XMP ${if (MetaParser.hasXmp(bytes)) "encontrado" else "NO encontrado"} en los primeros ${bytes.size} bytes, rating=$r")
        }
        ratingStore.put(obj.dedupKey, r ?: 0)
    }

    /**
     * Reads the rating of every photo on the card (loading pages as needed). Already known
     * ratings are skipped, so later scans are instant. Progress in [ratingScan].
     */
    fun startRatingScan() {
        if (scanJob?.isActive == true) return
        val c = client ?: return
        scanJob = scope.launch {
            AppLog.i("Camera", "Revisando valoraciones…")
            try {
                while (true) {
                    val pending = _objects.value.filter { it.kind != MediaKind.VIDEO && it.dedupKey !in ratings.value }
                    for (o in pending) {
                        scanRating(c, o)
                        publishScanProgress()
                    }
                    publishScanProgress()
                    if (pending.isEmpty() && !loadPage(c)) break
                }
                AppLog.i("Camera", "Valoraciones revisadas")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e("Camera", "Revisión de valoraciones interrumpida", e)
            } finally {
                _ratingScan.value = null
            }
        }
    }

    fun stopRatingScan() {
        scanJob?.cancel()
        scanJob = null
        _ratingScan.value = null
    }

    fun clearRatings() {
        stopRatingScan()
        ratingStore.clear()
        metaCache.evictAll()
    }

    private fun publishScanProgress() {
        val known = ratings.value
        val done = _objects.value.count { it.kind == MediaKind.VIDEO || it.dedupKey in known }
        _ratingScan.value = ScanProgress(done, handles.size)
    }

    /** Re-list handles and start again from the first page. */
    fun refreshObjects() {
        val c = client ?: return
        scope.launch {
            try {
                resetListing(c.listHandles())
                loadMore()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e("Camera", "No se pudo recargar la lista", e)
            }
        }
    }

    /**
     * Files newer than the last downloaded ones: walks from the newest file and stops after
     * [STOP_AFTER_KNOWN] consecutive files that [isDownloaded] already. Fetches info as needed.
     */
    suspend fun findNewObjects(isDownloaded: (CameraObject) -> Boolean): List<CameraObject> {
        val c = client ?: return emptyList()
        val known = _objects.value.associateBy { it.handle }
        val result = ArrayList<CameraObject>()
        var streak = 0
        for (h in handles) {
            val o = known[h] ?: c.getObjectInfo(h)
            if (o.kind == MediaKind.OTHER) continue
            if (isDownloaded(o)) {
                if (++streak >= STOP_AFTER_KNOWN) break
            } else {
                streak = 0
                result += o
            }
        }
        AppLog.i("Camera", "Nuevas sin descargar: ${result.size}")
        return result
    }

    private fun startSession(c: PtpIpClient) {
        sessionJob?.cancel()
        sessionJob = scope.launch {
            launch {
                c.events.collect { ev ->
                    when (ev) {
                        is PtpEvent.ObjectAdded -> launch {
                            try {
                                val o = c.getObjectInfo(ev.handle)
                                if (!handles.contains(o.handle)) {
                                    handles = listOf(o.handle) + handles
                                    resolved++
                                    _totalCount.value = handles.size
                                }
                                if (o.kind != MediaKind.OTHER) {
                                    _objects.update { l -> if (l.any { it.handle == o.handle }) l else listOf(o) + l }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                AppLog.e("Camera", "getObjectInfo(${ev.handle}) falló", e)
                            }
                        }
                        is PtpEvent.ObjectRemoved -> {
                            val idx = handles.indexOf(ev.handle)
                            if (idx >= 0) {
                                handles = handles.filterNot { it == ev.handle }
                                if (idx < resolved) resolved--
                                _totalCount.value = handles.size
                            }
                            _objects.update { l -> l.filterNot { it.handle == ev.handle } }
                        }
                        is PtpEvent.StorageChanged -> refreshObjects()
                        is PtpEvent.ConnectionLost -> reportConnectionLost(ev.reason)
                        else -> {}
                    }
                }
            }
            launch {
                var tick = 0
                while (true) {
                    delay(10_000)
                    if (transferring) continue
                    tick++
                    try {
                        c.ping()
                        if (tick % 6 == 0) {
                            val b = c.getBatteryLevel()
                            _state.update { s -> if (s is ConnState.Connected) s.copy(battery = b) else s }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLog.e("Camera", "Keep-alive falló", e)
                        reportConnectionLost("sin respuesta de la cámara")
                        return@launch
                    }
                }
            }
        }
    }

    /** Called when the session is known to be dead (events, keep-alive, Wi-Fi, or a failed download). */
    fun reportConnectionLost(reason: String) {
        val s = _state.value
        if (s !is ConnState.Connected) return
        if (!_state.compareAndSet(s, ConnState.Reconnecting(0))) return
        AppLog.e("Camera", "Conexión perdida: $reason")
        job = scope.launch { recover(reason) }
    }

    private suspend fun recover(reason: String) {
        try {
            sessionJob?.cancel()
            closeClient()
            if (!settings.autoReconnect) {
                fail("Conexión perdida: $reason")
                return
            }
            val waits = listOf(2_000L, 4_000L, 8_000L)
            var lastError = reason
            for ((i, w) in waits.withIndex()) {
                set(ConnState.Reconnecting(i + 1))
                delay(w)
                if (i > 0) { // after the first failed retry, re-request the Wi-Fi network too
                    wifi.release()
                    network = null
                }
                try {
                    openSession(i + 1)
                    return
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e.message ?: e.javaClass.simpleName
                    AppLog.e("Camera", "Reintento ${i + 1} falló", e)
                }
            }
            fail("No se pudo reconectar: $lastError")
        } catch (e: CancellationException) {
            throw e
        }
    }

    private companion object {
        const val PAGE_SIZE = 30
        const val HEADER_BYTES = 128 * 1024
        const val STOP_AFTER_KNOWN = 6
    }

    suspend fun thumbnail(obj: CameraObject): Bitmap? {
        thumbs.get(obj.dedupKey)?.let { return it }
        val c = client ?: return null
        return withContext(NonCancellable) {
            try {
                thumbs.put(obj.dedupKey, c.getThumbnail(obj.handle))
            } catch (e: Exception) {
                AppLog.e("Camera", "Miniatura de ${obj.fileName} falló", e)
                null
            }
        }
    }
}
