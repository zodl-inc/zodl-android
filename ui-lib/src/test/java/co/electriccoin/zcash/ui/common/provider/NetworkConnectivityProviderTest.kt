package co.electriccoin.zcash.ui.common.provider

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import io.mockk.CapturingSlot
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [NetworkConnectivityProviderImpl.observeOnline] follows the default network from the callbacks' own data (MOB-3048):
 * with Wi-Fi turned off and no other network, it must report offline even though `activeNetwork` read from inside
 * the callback can still return the Wi-Fi network that was just lost. A default network that Android blocks for the
 * app (an always-on VPN that blocks connections without it, while the VPN is down) is offline too.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NetworkConnectivityProviderTest {
    private val wifi = mockk<Network>()
    private val cellular = mockk<Network>()
    private val validated = capabilities(internet = true, validated = true)
    private val unvalidated = capabilities(internet = true, validated = false)

    @Test
    fun turningWifiOffWithNoOtherNetworkReportsOffline() =
        runTest {
            val callback = slot<ConnectivityManager.NetworkCallback>()
            val seen = observe(callback)
            callback.captured.onCapabilitiesChanged(wifi, validated)

            // The stale read this guards against: Android still names Wi-Fi as the active network.
            callback.captured.onLost(wifi)

            assertEquals(listOf(true, false), seen)
        }

    @Test
    fun wifiComingBackReportsOnline() =
        runTest {
            val callback = slot<ConnectivityManager.NetworkCallback>()
            val seen = observe(callback)
            callback.captured.onCapabilitiesChanged(wifi, validated)
            callback.captured.onLost(wifi)

            callback.captured.onCapabilitiesChanged(wifi, validated)

            assertEquals(listOf(true, false, true), seen)
        }

    @Test
    fun aNetworkAndroidHasNotValidatedIsOffline() =
        runTest {
            val callback = slot<ConnectivityManager.NetworkCallback>()
            val seen = observe(callback)

            callback.captured.onCapabilitiesChanged(wifi, unvalidated)

            assertEquals(listOf(true, false), seen)
        }

    @Test
    fun aLateLossOfTheOldDefaultNetworkKeepsTheNewOneOnline() =
        runTest {
            val callback = slot<ConnectivityManager.NetworkCallback>()
            val seen = observe(callback)
            callback.captured.onCapabilitiesChanged(wifi, validated)

            callback.captured.onCapabilitiesChanged(cellular, validated)
            callback.captured.onLost(wifi)

            assertEquals(listOf(true), seen)
        }

    @Test
    fun aValidatedNetworkBlockedForTheAppIsOffline() =
        runTest {
            val callback = slot<ConnectivityManager.NetworkCallback>()
            val seen = observe(callback)

            // The order Android uses for a new default network: capabilities first, then the blocked status.
            callback.captured.onCapabilitiesChanged(wifi, validated)
            callback.captured.onBlockedStatusChanged(wifi, true)

            assertEquals(listOf(true, false), seen)
        }

    @Test
    fun aNetworkNoLongerBlockedIsOnlineAgain() =
        runTest {
            val callback = slot<ConnectivityManager.NetworkCallback>()
            val seen = observe(callback)
            callback.captured.onCapabilitiesChanged(wifi, validated)
            callback.captured.onBlockedStatusChanged(wifi, true)

            callback.captured.onBlockedStatusChanged(wifi, false)

            assertEquals(listOf(true, false, true), seen)
        }

    @Test
    fun aBlockedNetworkStaysOfflineWhenItsCapabilitiesChange() =
        runTest {
            val callback = slot<ConnectivityManager.NetworkCallback>()
            val seen = observe(callback)
            callback.captured.onCapabilitiesChanged(wifi, validated)
            callback.captured.onBlockedStatusChanged(wifi, true)

            callback.captured.onCapabilitiesChanged(wifi, validated)

            assertEquals(listOf(true, false), seen)
        }

    @Test
    fun theNetworkStateTellsAMissingNetworkFromAnUnconfirmedOne() =
        runTest {
            val callback = slot<ConnectivityManager.NetworkCallback>()
            val seen = observeState(callback)

            callback.captured.onCapabilitiesChanged(wifi, unvalidated)
            callback.captured.onCapabilitiesChanged(wifi, validated)
            callback.captured.onBlockedStatusChanged(wifi, true)
            callback.captured.onLost(wifi)
            callback.captured.onCapabilitiesChanged(cellular, capabilities(internet = false, validated = false))
            callback.captured.onCapabilitiesChanged(cellular, validated)

            assertEquals(
                listOf(
                    NetworkState.ONLINE,
                    NetworkState.UNCONFIRMED,
                    NetworkState.ONLINE,
                    NetworkState.UNCONFIRMED,
                    NetworkState.NONE,
                    NetworkState.ONLINE,
                ),
                seen
            )
        }

    @Test
    fun aLateLossOfTheOldDefaultNetworkKeepsTheNetworkState() =
        runTest {
            val callback = slot<ConnectivityManager.NetworkCallback>()
            val seen = observeState(callback)

            callback.captured.onCapabilitiesChanged(cellular, unvalidated)
            callback.captured.onLost(wifi)

            assertEquals(listOf(NetworkState.ONLINE, NetworkState.UNCONFIRMED), seen)
        }

    @Test
    fun theStateTracksTheBlockedStatusPerNetwork() {
        val state = DefaultNetworkOnlineState<String>()
        assertTrue(state.onCapabilitiesChanged("wifi", isOnline = true))
        assertFalse(state.onBlockedStatusChanged("wifi", isBlocked = true))
        // A block on a network that is not the default does not take the default offline.
        assertTrue(state.onCapabilitiesChanged("cellular", isOnline = true))
        assertTrue(state.onBlockedStatusChanged("other", isBlocked = true))
        // Returning to the blocked Wi-Fi keeps it offline until Android unblocks it.
        assertFalse(state.onCapabilitiesChanged("wifi", isOnline = true))
        assertTrue(state.onBlockedStatusChanged("wifi", isBlocked = false))
        // A lost network forgets its block.
        assertFalse(state.onBlockedStatusChanged("wifi", isBlocked = true))
        assertFalse(state.onLost("wifi"))
        assertTrue(state.onCapabilitiesChanged("wifi", isOnline = true))
    }

    @Test
    fun theStateCountsALossOnlyForTheDefaultNetwork() {
        val state = DefaultNetworkOnlineState<String>()
        assertTrue(state.onCapabilitiesChanged("wifi", isOnline = true))
        assertTrue(state.onCapabilitiesChanged("cellular", isOnline = true))
        assertTrue(state.onLost("wifi"))
        assertFalse(state.onLost("cellular"))
        assertFalse(state.onLost("wifi"))
    }

    /**
     * Collects [NetworkConnectivityProviderImpl.observeOnline] at once and returns what it emits. Its manager's
     * `activeNetwork` stays Wi-Fi and validated throughout, the stale answer a callback can get.
     */
    private fun TestScope.observe(callback: CapturingSlot<ConnectivityManager.NetworkCallback>): List<Boolean> =
        collect(provider(callback).observeOnline())

    /** The same as [observe] for [NetworkConnectivityProviderImpl.observeNetworkState]. */
    private fun TestScope.observeState(
        callback: CapturingSlot<ConnectivityManager.NetworkCallback>
    ): List<NetworkState> = collect(provider(callback).observeNetworkState())

    private fun <T> TestScope.collect(flow: Flow<T>): List<T> {
        val seen = mutableListOf<T>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.collect { seen += it } }
        return seen
    }

    private fun provider(callback: CapturingSlot<ConnectivityManager.NetworkCallback>): NetworkConnectivityProvider {
        val manager = manager(callback)
        return NetworkConnectivityProviderImpl(
            mockk<Context> { every { getSystemService(Context.CONNECTIVITY_SERVICE) } returns manager }
        )
    }

    private fun manager(callback: CapturingSlot<ConnectivityManager.NetworkCallback>) =
        mockk<ConnectivityManager> {
            every { activeNetwork } returns wifi
            every { getNetworkCapabilities(wifi) } returns validated
            every { registerDefaultNetworkCallback(capture(callback)) } just runs
            every { unregisterNetworkCallback(any<ConnectivityManager.NetworkCallback>()) } just runs
        }

    private fun capabilities(
        internet: Boolean,
        validated: Boolean
    ) = mockk<NetworkCapabilities> {
        every { hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } returns internet
        every { hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } returns validated
    }
}
