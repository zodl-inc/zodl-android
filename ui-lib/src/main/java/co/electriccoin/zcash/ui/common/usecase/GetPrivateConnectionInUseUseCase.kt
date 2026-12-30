package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.provider.IsPrivateConnectionInUseProvider
import kotlinx.coroutines.flow.Flow

/** Whether the server the wallet uses right now hides the IP address without Tor, see the provider. */
class GetPrivateConnectionInUseUseCase(
    private val isPrivateConnectionInUseProvider: IsPrivateConnectionInUseProvider,
) {
    fun observe(): Flow<Boolean> = isPrivateConnectionInUseProvider.observe()
}
