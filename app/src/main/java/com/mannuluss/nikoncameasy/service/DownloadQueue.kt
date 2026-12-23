package com.mannuluss.nikoncameasy.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.mannuluss.nikoncameasy.log.AppLog
import com.mannuluss.nikoncameasy.ptp.CameraObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

sealed interface DlState {
    data object Pending : DlState
    data class Running(val done: Long, val total: Long, val mbPerSec: Float) : DlState
    data object Done : DlState
    data class Failed(val message: String) : DlState
    data object Cancelled : DlState
}

data class DlItem(val id: Long, val obj: CameraObject, val state: DlState, val uri: android.net.Uri? = null)

/** Application-level download queue; processed by [DownloadService]. */
object DownloadQueue {
    private val _items = MutableStateFlow<List<DlItem>>(emptyList())
    val items: StateFlow<List<DlItem>> = _items
    private val nextId = AtomicLong(1)
    @Volatile private var cancelledRunning = emptySet<Long>()

    fun enqueue(ctx: Context, objs: List<CameraObject>) {
        val active = _items.value.filter { it.state is DlState.Pending || it.state is DlState.Running }
            .map { it.obj.dedupKey }.toSet()
        val add = objs.filter { it.dedupKey !in active }.map { DlItem(nextId.getAndIncrement(), it, DlState.Pending) }
        if (add.isEmpty()) return
        _items.update { cur ->
            // A new batch starts clean: drop finished/cancelled leftovers once nothing is active.
            val idle = cur.none { it.state is DlState.Pending || it.state is DlState.Running }
            (if (idle) cur.filter { it.state is DlState.Failed } else cur) + add
        }
        AppLog.i("Descargas", "${add.size} archivo(s) en cola")
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
        } catch (e: Exception) {
            AppLog.e("Descargas", "No se pudo iniciar el servicio", e)
        }
    }

    fun nextPending(): DlItem? = _items.value.firstOrNull { it.state is DlState.Pending }
    fun hasPending(): Boolean = nextPending() != null

    fun setState(id: Long, state: DlState) =
        _items.update { l -> l.map { if (it.id == id) it.copy(state = state) else it } }

    fun setDone(id: Long, uri: android.net.Uri?) =
        _items.update { l -> l.map { if (it.id == id) it.copy(state = DlState.Done, uri = uri) else it } }

    fun isCancelled(id: Long): Boolean = id in cancelledRunning

    fun cancel(id: Long) {
        _items.update { l ->
            l.map {
                when {
                    it.id != id -> it
                    it.state is DlState.Pending -> it.copy(state = DlState.Cancelled)
                    else -> it
                }
            }
        }
        if (_items.value.any { it.id == id && it.state is DlState.Running }) cancelledRunning = cancelledRunning + id
    }

    fun cancelAll() {
        val running = _items.value.filter { it.state is DlState.Running }.map { it.id }
        cancelledRunning = cancelledRunning + running
        _items.update { l -> l.map { if (it.state is DlState.Pending) it.copy(state = DlState.Cancelled) else it } }
    }

    fun clearFinished() {
        _items.update { l -> l.filter { it.state is DlState.Pending || it.state is DlState.Running } }
    }

    /** Drops Done/Cancelled items when nothing is pending or running (keeps Failed for retry). */
    fun clearSettled() {
        _items.update { l ->
            if (l.any { it.state is DlState.Pending || it.state is DlState.Running }) l
            else l.filter { it.state is DlState.Failed }
        }
    }

    fun dismissFailed() {
        _items.update { l -> l.filterNot { it.state is DlState.Failed } }
    }

    fun retryFailed(ctx: Context) {
        val failed = _items.value.filter { it.state is DlState.Failed }.map { it.obj }
        if (failed.isEmpty()) return
        dismissFailed()
        enqueue(ctx, failed)
    }
}
