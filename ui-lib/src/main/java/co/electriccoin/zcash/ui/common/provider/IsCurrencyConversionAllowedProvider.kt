package co.electriccoin.zcash.ui.common.provider

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Whether an exchange rate may be requested: only where the request doesn't expose the IP address, which is over Tor or
 * while the wallet is on the private connection. Anywhere else a currency conversion that is turned on pauses.
 */
class IsCurrencyConversionAllowedProvider(
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
    private val isPrivateConnectionInUseProvider: IsPrivateConnectionInUseProvider,
) {
    /** Emits nothing until both the Tor setting and the wallet are loaded. */
    fun observe(): Flow<Boolean> =
        combine(
            isTorEnabledStorageProvider.observe(),
            isPrivateConnectionInUseProvider.observe()
        ) { isTorEnabled, isPrivateConnectionInUse ->
            isTorEnabled == true || isPrivateConnectionInUse
        }.distinctUntilChanged()
}
