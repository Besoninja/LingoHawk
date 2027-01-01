package app.unilingo.translator

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.StatFs
import app.unilingo.core.domain.DeviceStatus
import app.unilingo.core.domain.NetworkState
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

class AndroidDeviceStatus(private val context: Context) : DeviceStatus {
    override val network: Flow<NetworkState> = states { it.state() }

    override val internet: Flow<NetworkState> =
        states { if (it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) it.state() else NetworkState.Offline }

    private fun states(state: (NetworkCapabilities) -> NetworkState): Flow<NetworkState> = callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(state(capabilities))
            }

            override fun onLost(network: Network) {
                trySend(NetworkState.Offline)
            }
        }
        // The callback stays silent when there is no network at all.
        trySend(manager.getNetworkCapabilities(manager.activeNetwork)?.let(state) ?: NetworkState.Offline)
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.conflate().distinctUntilChanged()

    // ML Kit keeps its models in this app's private storage.
    override fun freeBytes(): Long = StatFs(context.filesDir.path).availableBytes

    private fun NetworkCapabilities.state() = when {
        !hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> NetworkState.Offline
        hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> NetworkState.Unmetered
        else -> NetworkState.Metered
    }
}
