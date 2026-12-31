package co.electriccoin.zcash.ui.common.provider

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Whether the server the wallet uses right now hides the IP address without Tor. It follows the wallet's own endpoint,
 * not the chosen connection mode, so a public server that only stands in for the private connection doesn't count. Nor
 * does a gateway behind a relay that is not known to be independent.
 */
class IsPrivateConnectionInUseProvider(
    private val persistableWalletProvider: PersistableWalletProvider,
    private val lightWalletEndpointProvider: LightWalletEndpointProvider,
) {
    /** Emits nothing until the wallet is loaded. Without a wallet it is false. */
    fun observe(): Flow<Boolean> =
        persistableWalletProvider.persistableWallet
            .map { it?.endpoint }
            .distinctUntilChanged()
            .map { endpoint ->
                endpoint != null &&
                    lightWalletEndpointProvider.isOhttpGateway(endpoint) &&
                    lightWalletEndpointProvider.usesIndependentRelay(endpoint.host)
            }.distinctUntilChanged()
}
