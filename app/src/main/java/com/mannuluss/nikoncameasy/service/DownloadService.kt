package com.mannuluss.nikoncameasy.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.mannuluss.nikoncameasy.App
import com.mannuluss.nikoncameasy.camera.ConnState
import com.mannuluss.nikoncameasy.log.AppLog
import com.mannuluss.nikoncameasy.ptp.TransferCancelledException
import com.mannuluss.nikoncameasy.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var worker: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Descargas", NotificationManager.IMPORTANCE_LOW))
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nikoncameasy:download")
            .apply { acquire(2 * 60 * 60 * 1000L) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            AppLog.i("Descargas", "Cancelar todo desde la notificación")
            DownloadQueue.cancelAll()
        }
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        if (worker?.isActive != true) startWorker()
        return START_NOT_STICKY
    }

    private fun startWorker() {
        worker = scope.launch {
            val notifier = launch {
                DownloadQueue.items.collect {
                    getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
                    delay(500)
                }
            }
            try {
                while (true) {
                    val item = DownloadQueue.nextPending() ?: break
                    process(item)
                }
            } finally {
                notifier.cancel()
            }
            if (DownloadQueue.hasPending()) startWorker() else stopSelf()
        }
    }

    private suspend fun process(item: DlItem) {
        val app = App.container
        val camera = app.camera
        for (attempt in 0..1) {
            val c = camera.client
            if (c == null) {
                DownloadQueue.setState(item.id, DlState.Failed("Cámara no conectada"))
                return
            }
            val t0 = SystemClock.elapsedRealtime()
            var last = 0L
            DownloadQueue.setState(item.id, DlState.Running(0, item.obj.sizeBytes, 0f))
            camera.transferring = true
            try {
                AppLog.i("Descargas", "Descargando ${item.obj.fileName} (${item.obj.sizeBytes} B)")
                val savedUri = app.mediaSaver.save(c, item.obj, { done, total ->
                    val now = SystemClock.elapsedRealtime()
                    if (now - last > 250) {
                        last = now
                        val secs = ((now - t0) / 1000f).coerceAtLeast(0.001f)
                        DownloadQueue.setState(item.id, DlState.Running(done, total, done / 1048576f / secs))
                    }
                }, { DownloadQueue.isCancelled(item.id) })
                DownloadQueue.setDone(item.id, savedUri)
                app.downloadIndex.add(item.obj.dedupKey)
                AppLog.i("Descargas", "Listo ${item.obj.fileName}")
                return
            } catch (e: TransferCancelledException) {
                AppLog.i("Descargas", "Cancelado ${item.obj.fileName}")
                DownloadQueue.setState(item.id, DlState.Cancelled)
                return
            } catch (e: CancellationException) {
                DownloadQueue.setState(item.id, DlState.Cancelled)
                throw e
            } catch (e: Exception) {
                AppLog.e("Descargas", "Falló ${item.obj.fileName}", e)
                if (attempt == 0 && e is IOException) {
                    camera.reportConnectionLost("descarga interrumpida")
                    delay(1500)
                    val ok = withTimeoutOrNull(30_000) { camera.state.first { it is ConnState.Connected } } != null
                    if (ok) {
                        AppLog.i("Descargas", "Reconectado, reintentando ${item.obj.fileName}")
                        continue
                    }
                }
                DownloadQueue.setState(item.id, DlState.Failed(e.message ?: e.javaClass.simpleName))
                return
            } finally {
                camera.transferring = false
            }
        }
    }

    private fun buildNotification(): Notification {
        val items = DownloadQueue.items.value
        val relevant = items.filter { it.state !is DlState.Cancelled }
        val total = relevant.size
        val done = relevant.count { it.state is DlState.Done || it.state is DlState.Failed }
        val running = items.firstOrNull { it.state is DlState.Running }
        val text = if (running != null) "Descargando ${done + 1}/$total — ${running.obj.fileName}" else "Preparando descargas…"
        val cancelPi = PendingIntent.getService(
            this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val openPi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Nikon Cam Easy")
            .setContentText(text)
            .setContentIntent(openPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Cancelar", cancelPi)
        val st = running?.state as? DlState.Running
        if (st != null && st.total > 0) {
            b.setProgress(1000, (st.done * 1000 / st.total).toInt(), false)
        } else {
            b.setProgress(0, 0, true)
        }
        return b.build()
    }

    override fun onDestroy() {
        scope.cancel()
        DownloadQueue.cancelAll()
        App.container.camera.transferring = false
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIF_ID = 42
        const val ACTION_CANCEL = "com.mannuluss.nikoncameasy.CANCEL"
    }
}
