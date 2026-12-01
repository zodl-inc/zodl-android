package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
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
 * changes nothing once its proposal is fully built (for Keystone and Ledger, with its PCZT); otherwise the
 * proposal is rebuilt, so a selection whose build was cancelled never leaves Confirm waiting. When the tapped
 * provider has no quote to show, the selection falls back to another provider's quote and the proposal is built
 * for that one. The previous proposal is dropped first. When the new one cannot be built, the next-best quote's is
 * built instead and the quote screen shows that quote; only when no quote can be built does the failure close the
 * quote screen, which has no quote left to show, and is then routed like a failure after a quote request (see
 * [CreateSwapProposalUseCase.build]).
 */
class SelectSwapProviderUseCase(
    private val swapRepository: SwapAggregatorRepository,
    private val createSwapProposal: CreateSwapProposalUseCase,
) {
    suspend operator fun invoke(provider: SwapProvider) =
        withContext(Dispatchers.Default) {
            val shown = swapRepository.quote.settled() as? SwapQuoteData.Success
            if (shown != null && shown.quote.provider == provider && shown.quote.isReady()) return@withContext
            val round = swapRepository.round
            createSwapProposal.clearProposals()
            swapRepository.selectProvider(provider)
            val selected = swapRepository.quote.settled() as? SwapQuoteData.Success ?: return@withContext
            if (!selected.quote.destinationAsset.isZCashAsset) {
                createSwapProposal(selected.quote, swapRepository, isQuoteScreenOpen = true, round = round)
            }
        }

    /** A swap into ZEC needs no proposal; any other quote is ready once its whole deposit proposal is built. */
    private suspend fun SwapQuote.isReady(): Boolean =
        destinationAsset.isZCashAsset || createSwapProposal.isBuilt(this)

    private suspend fun Flow<SwapQuoteData?>.settled() =
        first { it != null && it != SwapQuoteData.Loading }
}
