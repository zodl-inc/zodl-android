package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.isZCashAsset
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Switches the quote screen to [SwapProvider]'s quote and rebuilds the deposit proposal for the quote then shown,
 * so the proposal that can be confirmed always pays the quote on screen. Tapping the provider already shown
 * changes nothing. When the tapped provider has no quote to show, the selection falls back to another provider's
 * quote and the proposal is built for that one, so Confirm never waits for a proposal that is never built. The
 * previous proposal is dropped first; a failure to build the new one is routed like a failure after a quote
 * request (see [CreateSwapProposalUseCase]).
 */
class SelectSwapProviderUseCase(
    private val swapRepository: SwapAggregatorRepository,
    private val createSwapProposal: CreateSwapProposalUseCase,
) {
    suspend operator fun invoke(provider: SwapProvider) =
        withContext(Dispatchers.Default) {
            val shown = swapRepository.quote.settled() as? SwapQuoteData.Success
            if (shown?.quote?.provider == provider) return@withContext
            createSwapProposal.clearProposals()
            swapRepository.selectProvider(provider)
            val selected = swapRepository.quote.settled() as? SwapQuoteData.Success ?: return@withContext
            if (!selected.quote.destinationAsset.isZCashAsset) {
                createSwapProposal(selected.quote, swapRepository)
            }
        }

    private suspend fun Flow<SwapQuoteData?>.settled() =
        first { it != null && it != SwapQuoteData.Loading }
}
