package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.screen.send.model.RecipientAddressState

/**
 * Resolves what the send form needs to know about a recipient, once per address: its [AddressType], and for a unified
 * address whether it is PQ-only, i.e. paid through a post-quantum (ZIP 333) output
 * ([RecipientAddressState.isTPQ]). The SDK still reports such an address as [AddressType.Unified].
 */
class ResolveRecipientAddressUseCase(
    private val synchronizerProvider: SynchronizerProvider
) {
    suspend operator fun invoke(address: String): RecipientAddressState {
        val synchronizer = synchronizerProvider.getSynchronizer()
        val type = synchronizer.validateAddress(address)
        return RecipientAddressState.new(
            address = address,
            type = type,
            isTPQ = type == AddressType.Unified && synchronizer.isTPQAddress(address)
        )
    }
}
