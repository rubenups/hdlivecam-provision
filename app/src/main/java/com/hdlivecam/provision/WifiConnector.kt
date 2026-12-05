package com.hdlivecam.provision

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.PatternMatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Conecta el proceso a la Wi-Fi abierta de la cámara (SSID que empieza por "Care-AP").
 *
 * - API 29+ (Android 10+): ConnectivityManager + WifiNetworkSpecifier con patrón de SSID
 *   por prefijo, red abierta, SIN NET_CAPABILITY_INTERNET. El sistema enseña un diálogo
 *   «¿conectar a Care-AP…?» que el usuario acepta.
 * - API < 29: fallback con WifiManager.addNetwork/enableNetwork (red abierta).
 *
 * En onAvailable se enlaza el PROCESO a esa red (bindProcessToNetwork) para que todos los
 * sockets salgan por la Wi-Fi de la cámara (esa red no tiene Internet; sin el bind, Android
 * enruta por los datos móviles y no se llega a la cámara). El callback se mantiene vivo toda
 * la sesión y se libera al acabar con close().
 */
class WifiConnector(context: Context) {

    private val appContext = context.applicationContext
    private val cm =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private var callback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var boundNetwork: Network? = null

    companion object {
        const val SSID_PREFIX = "Care-AP"
    }

    /**
     * Pide y espera la red de la cámara. Devuelve el Network ya enlazado al proceso.
     * Lanza excepción en caso de que el usuario cancele o no se pueda conectar.
     */
    suspend fun connect(): Network =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) connectSpecifier()
        else connectLegacy()

    private suspend fun connectSpecifier(): Network = suspendCancellableCoroutine { cont ->
        val specifier = WifiNetworkSpecifier.Builder()
            .setSsidPattern(PatternMatcher(SSID_PREFIX, PatternMatcher.PATTERN_PREFIX))
            .build()

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()

        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                cm.bindProcessToNetwork(network)
                boundNetwork = network
                if (cont.isActive) cont.resume(network)
            }

            override fun onUnavailable() {
                if (cont.isActive) cont.resumeWithException(
                    RuntimeException("No se pudo conectar a la Wi-Fi de la cámara (Care-AP…). ¿La aceptaste en el diálogo?")
                )
            }
        }
        callback = cb
        cont.invokeOnCancellation { close() }

        try {
            cm.requestNetwork(request, cb)
        } catch (e: Exception) {
            if (cont.isActive) cont.resumeWithException(e)
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun connectLegacy(): Network = suspendCancellableCoroutine { cont ->
        val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        if (!wifi.isWifiEnabled) wifi.isWifiEnabled = true

        val ssid = findCareAp(wifi)
        if (ssid == null) {
            if (cont.isActive) cont.resumeWithException(
                RuntimeException("No se encontró ninguna red Care-AP… en el escaneo. Acerca el móvil y reinicia la cámara.")
            )
            return@suspendCancellableCoroutine
        }

        val conf = WifiConfiguration().apply {
            SSID = "\"" + ssid + "\""
            allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE) // red abierta
        }
        val netId = wifi.addNetwork(conf)
        if (netId == -1) {
            if (cont.isActive) cont.resumeWithException(
                RuntimeException("No se pudo añadir la red de la cámara.")
            )
            return@suspendCancellableCoroutine
        }

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // Comprueba que la red asociada es la de la cámara antes de enlazar el proceso.
                val current = wifi.connectionInfo?.ssid?.trim('"')
                if (current != null && current.startsWith(SSID_PREFIX)) {
                    cm.bindProcessToNetwork(network)
                    boundNetwork = network
                    if (cont.isActive) cont.resume(network)
                }
            }
        }
        callback = cb
        cont.invokeOnCancellation { close() }
        cm.registerNetworkCallback(request, cb)

        wifi.disconnect()
        wifi.enableNetwork(netId, true)
        wifi.reconnect()
    }

    @Suppress("DEPRECATION")
    private fun findCareAp(wifi: WifiManager): String? = try {
        wifi.startScan()
        wifi.scanResults.firstOrNull { it.SSID != null && it.SSID.startsWith(SSID_PREFIX) }?.SSID
    } catch (e: Exception) {
        null
    }

    /** El Network de la cámara (para enlazar sockets de forma explícita). */
    fun network(): Network? = boundNetwork

    /** Libera la red y el callback. Hay que llamarlo siempre al terminar. */
    fun close() {
        try {
            cm.bindProcessToNetwork(null)
        } catch (_: Exception) {
        }
        callback?.let {
            try {
                cm.unregisterNetworkCallback(it)
            } catch (_: Exception) {
            }
        }
        callback = null
        boundNetwork = null
    }
}
