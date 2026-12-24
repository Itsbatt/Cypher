package com.cypher.music.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Evaluates whether [hasInternet] and [isValidated] indicate a usable internet connection.
 */
internal fun isNetworkValidatedOnline(
    hasInternet: Boolean,
    isValidated: Boolean
): Boolean = hasInternet && isValidated

/**
 * Observes the system default network and exposes [isOffline] reactively.
 *
 * Uses [ConnectivityManager.registerDefaultNetworkCallback] (supported on API 29+)
 * and checks both `NET_CAPABILITY_INTERNET` and `NET_CAPABILITY_VALIDATED` so captive
 * portals or disconnected Wi-Fi networks without internet access are treated as offline.
 */
class NetworkConnectivityMonitor(context: Context) {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _isOffline = MutableStateFlow(!checkIsOnline())
    val isOffline: StateFlow<Boolean> = _isOffline.asStateFlow()

    private var registered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _isOffline.value = !checkIsOnline()
        }

        override fun onLost(network: Network) {
            _isOffline.value = !checkIsOnline()
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            val online = isNetworkValidatedOnline(
                hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                isValidated = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            )
            _isOffline.value = !online
        }

        override fun onUnavailable() {
            _isOffline.value = true
        }
    }

    init {
        start()
    }

    private fun start() {
        val cm = connectivityManager ?: return
        if (registered) return
        runCatching {
            cm.registerDefaultNetworkCallback(networkCallback)
            registered = true
        }
    }

    fun stop() {
        val cm = connectivityManager ?: return
        if (!registered) return
        runCatching {
            cm.unregisterNetworkCallback(networkCallback)
            registered = false
        }
    }

    fun checkIsOnline(): Boolean {
        val cm = connectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return isNetworkValidatedOnline(
            hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        )
    }
}
