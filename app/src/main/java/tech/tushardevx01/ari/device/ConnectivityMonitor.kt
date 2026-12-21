package tech.tushardevx01.ari.device

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface ConnectivityMonitor {
    val isOnline: StateFlow<Boolean>
    fun isCurrentlyOnline(): Boolean
    fun release() {}
}

class StaticConnectivityMonitor(initialOnline: Boolean = true) : ConnectivityMonitor {
    private val _isOnline = MutableStateFlow(initialOnline)
    override val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    override fun isCurrentlyOnline(): Boolean = _isOnline.value

    fun setOnline(online: Boolean) {
        _isOnline.value = online
    }
}

/**
 * Observes Android network connectivity transitions via [ConnectivityManager]
 * without blocking or performing active network probes.
 */
class AndroidConnectivityMonitor(context: Context) : ConnectivityMonitor {
    private val connectivityManager: ConnectivityManager? =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _isOnline = MutableStateFlow(evaluateOnline())
    override val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _isOnline.value = evaluateOnline()
        }

        override fun onLost(network: Network) {
            _isOnline.value = evaluateOnline()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            _isOnline.value = evaluateOnline()
        }
    }

    init {
        runCatching {
            connectivityManager?.registerDefaultNetworkCallback(callback)
        }
    }

    override fun isCurrentlyOnline(): Boolean {
        val current = evaluateOnline()
        _isOnline.value = current
        return current
    }

    override fun release() {
        runCatching {
            connectivityManager?.unregisterNetworkCallback(callback)
        }
    }

    private fun evaluateOnline(): Boolean {
        val cm = connectivityManager ?: return true
        return runCatching {
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        }.getOrDefault(true)
    }
}
