package app.unilingo.translator

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import app.unilingo.core.domain.NetworkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 35], application = Application::class)
class AndroidDeviceStatusTest {
    private val app = RuntimeEnvironment.getApplication()
    private val manager = shadowOf(app.getSystemService(ConnectivityManager::class.java))
    private val network: Network = ShadowNetwork.newInstance(7)

    private fun capabilities(vararg all: Int): NetworkCapabilities =
        ShadowNetworkCapabilities.newInstance().also { c -> all.forEach { shadowOf(c).addCapability(it) } }

    @Test
    fun onlyAConfirmedConnectionCountsAsInternetAndChangesAreFollowed() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val seen = mutableListOf<NetworkState>()
        val before = manager.networkCallbacks.size
        AndroidDeviceStatus(app).internet.onEach { seen += it }.launchIn(scope)
        val callback = manager.networkCallbacks.last()
        val internet = NetworkCapabilities.NET_CAPABILITY_INTERNET
        val validated = NetworkCapabilities.NET_CAPABILITY_VALIDATED
        val free = NetworkCapabilities.NET_CAPABILITY_NOT_METERED

        seen.clear()
        callback.onCapabilitiesChanged(network, capabilities(internet, validated, free))
        assertEquals(NetworkState.Unmetered, seen.last())
        // Wi-Fi of a hotel that has not let the phone in yet.
        callback.onCapabilitiesChanged(network, capabilities(internet, free))
        assertEquals(NetworkState.Offline, seen.last())
        callback.onCapabilitiesChanged(network, capabilities(internet, validated))
        assertEquals(NetworkState.Metered, seen.last())
        callback.onLost(network)
        assertEquals(NetworkState.Offline, seen.last())

        scope.cancel()
        assertEquals("the callback is given back", before, manager.networkCallbacks.size)
    }

    @Test
    fun languageDownloadsKeepTheirOldRule() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val seen = mutableListOf<NetworkState>()
        AndroidDeviceStatus(app).network.onEach { seen += it }.launchIn(scope)
        manager.networkCallbacks.last().onCapabilitiesChanged(network, capabilities(NetworkCapabilities.NET_CAPABILITY_INTERNET))
        assertTrue(seen.last() == NetworkState.Metered)
        scope.cancel()
    }
}
