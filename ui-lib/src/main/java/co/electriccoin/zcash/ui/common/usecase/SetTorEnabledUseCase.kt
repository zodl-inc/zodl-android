package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.provider.IsSlowTorOfferAnsweredStorageProvider
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider

/** Stores the Tor setting. Turned off for good, Tor also forgets the answer to the slow Tor offer. */
class SetTorEnabledUseCase(
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
    private val isSlowTorOfferAnsweredStorageProvider: IsSlowTorOfferAnsweredStorageProvider,
) {
    suspend operator fun invoke(enabled: Boolean) {
        isTorEnabledStorageProvider.store(enabled)
        if (!enabled) isSlowTorOfferAnsweredStorageProvider.clear()
    }
}
