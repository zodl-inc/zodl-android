package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.provider.NetworkConnectivityProvider
import co.electriccoin.zcash.ui.common.provider.NetworkState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Whether the app may offer to turn Tor off, or to continue without it. Only while the phone is online: otherwise Tor
 * is not what fails, and giving it up would not help.
 */
class GetTorOffOfferUseCase(
    private val networkConnectivityProvider: NetworkConnectivityProvider,
) {
    suspend operator fun invoke(): Boolean = observe().first()

    fun observe(): Flow<Boolean> =
        networkConnectivityProvider
            .observeNetworkState()
            .map { it == NetworkState.ONLINE }
            .distinctUntilChanged()
}
