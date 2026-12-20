package com.mannuluss.nikoncameasy.wifi

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import com.mannuluss.nikoncameasy.log.AppLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.io.IOException

/** Connects to the camera's Wi-Fi access point (no internet) and binds the process to it. */
class CameraWifi(ctx: Context) {
    private val cm = ctx.getSystemService(ConnectivityManager::class.java)
    private val wm = ctx.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)

    /** Apps can't turn Wi-Fi on since Android 10; the UI opens the system Wi-Fi panel instead. */
    fun isEnabled(): Boolean = wm?.isWifiEnabled ?: true
    private var callback: ConnectivityManager.NetworkCallback? = null

    private val _lost = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Emits when the camera network disappears after having been available. */
    val lost: SharedFlow<Unit> = _lost

    suspend fun connect(ssid: String, password: String): Network {
        release()
        if (!isEnabled()) throw WifiDisabledException()
        val specBuilder = WifiNetworkSpecifier.Builder().setSsid(ssid)
        if (password.isNotBlank()) specBuilder.setWpa2Passphrase(password)
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specBuilder.build())
            .build()

        val result = CompletableDeferred<Network>()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                AppLog.i("WiFi", "Red disponible: $network")
                cm.bindProcessToNetwork(network)
                result.complete(network)
            }

            override fun onUnavailable() {
                AppLog.e("WiFi", "Red no disponible (tiempo agotado o rechazada)")
                result.completeExceptionally(IOException("No se encontró la red \"$ssid\" (tiempo agotado o rechazada)"))
            }

            override fun onLost(network: Network) {
                AppLog.e("WiFi", "Red perdida: $network")
                _lost.tryEmit(Unit)
            }
        }
        callback = cb
        AppLog.i("WiFi", "Solicitando red \"$ssid\"")
        try {
            cm.requestNetwork(request, cb, 30_000)
            return result.await()
        } catch (e: Throwable) {
            release()
            throw e
        }
    }

    fun release() {
        callback?.let {
            try {
                cm.unregisterNetworkCallback(it)
            } catch (_: Exception) {
            }
        }
        callback = null
        try {
            cm.bindProcessToNetwork(null)
        } catch (_: Exception) {
        }
    }
}

class WifiDisabledException : IOException("El Wi-Fi del teléfono está apagado")
