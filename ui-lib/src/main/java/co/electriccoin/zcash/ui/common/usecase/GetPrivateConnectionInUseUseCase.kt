package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.provider.LightWalletEndpointProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Whether the server the wallet uses right now hides the IP address without Tor. It follows the wallet's own endpoint,
 * not the chosen connection mode, so a public server that only stands in for the private connection doesn't count. Nor
 * does a gateway behind a relay that is not known to be independent.
 */
class GetPrivateConnectionInUseUseCase(
    private val getSelectedEndpoint: GetSelectedEndpointUseCase,
    private val lightWalletEndpointProvider: LightWalletEndpointProvider,
) {
    fun observe(): Flow<Boolean> =
        getSelectedEndpoint
            .observe()
            .map { endpoint ->
                endpoint != null &&
                    lightWalletEndpointProvider.isOhttpGateway(endpoint) &&
                    lightWalletEndpointProvider.usesIndependentRelay(endpoint.host)
            }.distinctUntilChanged()
}
