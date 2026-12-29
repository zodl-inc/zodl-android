package co.electriccoin.zcash.ui.common.provider

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/** What the default network offers this app. */
enum class NetworkState {
    /** There is no default network, or it has no internet capability. */
    NONE,

    /**
     * There is a network, but Android has not validated its internet access (a captive portal, a failed check), or
     * blocks it for this app. A server may still answer over it.
     */
    UNCONFIRMED,

    /** The network has validated internet access and is not blocked. */
    ONLINE,
}

/**
 * Checks whether the device has network connectivity. Used to exclude offline scenarios from gateway
 * health checks: offline failures should not count as gateway outages.
 */
interface NetworkConnectivityProvider {
    /**
     * Returns true if the device has an active network connection (cellular, Wi-Fi, etc.), false if
     * the device is offline.
     */
    fun isOnline(): Boolean

    /**
     * Emits whether the device is online now and on every change. The default only reports the current state, for
     * implementations that cannot observe changes.
     */
    fun observeOnline(): Flow<Boolean> = flow { emit(isOnline()) }

    /**
     * Emits the [NetworkState] now and on every change; [observeOnline] is whether it is [NetworkState.ONLINE]. The
     * default only reports the current state, for implementations that cannot observe changes.
     */
    fun observeNetworkState(): Flow<NetworkState> =
        flow { emit(if (isOnline()) NetworkState.ONLINE else NetworkState.NONE) }
}

class NetworkConnectivityProviderImpl(
    private val context: Context
) : NetworkConnectivityProvider {
    override fun observeOnline(): Flow<Boolean> =
        observeNetworkState()
            .map { it == NetworkState.ONLINE }
            .distinctUntilChanged()

    /**
     * Follows the default network with what each callback delivers. Asking [ConnectivityManager] for the active
     * network from inside a callback can return the network that was just lost (Android documents those reads as
     * racy there), which left this flow online with Wi-Fi off and no other network (MOB-3048). The first value
     * is read outside a callback; from API 26 every `onAvailable` is followed by `onCapabilitiesChanged`, so the
     * callbacks below are enough after it.
     *
     * A default network that Android blocks for this app is not online, as `activeNetwork` (null then) made it
     * before: with an always-on VPN set to block connections without it, a validated Wi-Fi is blocked while the VPN
     * is down or reconnecting. From API 29 Android reports that through `onBlockedStatusChanged`, right after
     * `onCapabilitiesChanged` for each new default network.
     */
    override fun observeNetworkState(): Flow<NetworkState> =
        callbackFlow {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (manager == null) {
                trySend(NetworkState.ONLINE)
                awaitClose { }
                return@callbackFlow
            }
            val state = DefaultNetworkOnlineState<Network>()
            val callback =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onCapabilitiesChanged(
                        network: Network,
                        networkCapabilities: NetworkCapabilities
                    ) {
                        state.onCapabilitiesChanged(
                            network = network,
                            isOnline = networkCapabilities.isOnline(),
                            hasInternet = networkCapabilities.hasInternet()
                        )
                        trySend(state.networkState)
                    }

                    override fun onBlockedStatusChanged(
                        network: Network,
                        blocked: Boolean
                    ) {
                        state.onBlockedStatusChanged(network, blocked)
                        trySend(state.networkState)
                    }

                    override fun onLost(network: Network) {
                        state.onLost(network)
                        trySend(state.networkState)
                    }
                }
            trySend(manager.activeNetworkState())
            manager.registerDefaultNetworkCallback(callback)
            awaitClose { manager.unregisterNetworkCallback(callback) }
        }.distinctUntilChanged()

    override fun isOnline(): Boolean {
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (connectivityManager == null) {
            // If we can't get the service, assume online (fail open).
            return true
        }
        return connectivityManager.activeNetworkState() == NetworkState.ONLINE
    }
}

private fun ConnectivityManager.activeNetworkState(): NetworkState {
    val capabilities = activeNetwork?.let { getNetworkCapabilities(it) }
    return when {
        capabilities == null || !capabilities.hasInternet() -> NetworkState.NONE
        capabilities.isOnline() -> NetworkState.ONLINE
        else -> NetworkState.UNCONFIRMED
    }
}

private fun NetworkCapabilities.hasInternet() = hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)

/** Online means the network offers internet access and Android has validated it. */
private fun NetworkCapabilities.isOnline() =
    hasInternet() &&
        hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

/**
 * Whether the default network is online, and its [NetworkState], from the default-network callbacks alone ([N] is the
 * network handle).
 * Online means the default network has validated internet access and Android does not block it for this app.
 * A loss counts only for the network it names: when the default moves from Wi-Fi to cellular, a late `onLost` for
 * Wi-Fi must not turn a working cellular connection into "offline".
 */
internal class DefaultNetworkOnlineState<N : Any> {
    private var current: N? = null
    private var hasValidatedInternet = false
    private var hasInternet = false
    private val blocked = mutableSetOf<N>()

    private val online: Boolean
        get() = current?.let { hasValidatedInternet && it !in blocked } ?: false

    val networkState: NetworkState
        get() =
            when {
                current == null || !hasInternet -> NetworkState.NONE
                online -> NetworkState.ONLINE
                else -> NetworkState.UNCONFIRMED
            }

    /**
     * The default network is [network]; [isOnline] says whether it has validated internet and [hasInternet] whether it
     * offers internet at all. Returns whether the default network is online now, as the other callbacks do.
     */
    fun onCapabilitiesChanged(
        network: N,
        isOnline: Boolean,
        hasInternet: Boolean = isOnline
    ): Boolean {
        current = network
        hasValidatedInternet = isOnline
        this.hasInternet = hasInternet
        return online
    }

    /** Android blocks [network] for this app, or no longer does. Returns the new state. */
    fun onBlockedStatusChanged(
        network: N,
        isBlocked: Boolean
    ): Boolean {
        if (isBlocked) blocked += network else blocked -= network
        return online
    }

    /** [network] is gone. Returns the new state: offline when it was the default network, unchanged otherwise. */
    fun onLost(network: N): Boolean {
        blocked -= network
        if (current == null || network == current) {
            current = null
            hasValidatedInternet = false
            hasInternet = false
        }
        return online
    }
}
