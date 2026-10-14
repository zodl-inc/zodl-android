package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.isZCashAsset
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Switches the quote screen to [SwapProvider]'s quote and rebuilds the deposit proposal for it, so the proposal
 * that can be confirmed always pays the quote on screen. The previous proposal is dropped first; a failure to
 * build the new one is routed like a failure after a quote request (see [CreateSwapProposalUseCase]).
 */
class SelectSwapProviderUseCase(
    private val swapRepository: SwapAggregatorRepository,
    private val createSwapProposal: CreateSwapProposalUseCase,
) {
    suspend operator fun invoke(provider: SwapProvider) =
        withContext(Dispatchers.Default) {
            createSwapProposal.clearProposals()
            swapRepository.selectProvider(provider)
            val selected =
                swapRepository.quote.first { it != null && it != SwapQuoteData.Loading } as? SwapQuoteData.Success
                    ?: return@withContext
            if (selected.quote.provider == provider && !selected.quote.destinationAsset.isZCashAsset) {
                createSwapProposal(selected.quote, swapRepository)
            }
        }
}
