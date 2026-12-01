package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.screen.swap.mismatch.toMismatchArgs
import co.electriccoin.zcash.ui.screen.swap.quote.SwapQuoteArgs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.math.BigDecimal

/**
 * Requests a swap quote and, for a swap from ZEC, builds the deposit proposal of the selected quote before the
 * quote screen opens. Every quote source asked (NEAR, SwapKit) uses its own fresh shielded address of the account
 * as the ZEC side of the swap: the refund address of a swap from ZEC, the destination of a swap into ZEC. A
 * provider puts that address on-chain in its swap memo, so sharing one would link the quotes of different sources;
 * the providers one SwapKit request routes share that request's address.
 *
 * When the selected quote's deposit cannot be built, the next-best quote of the round is built instead, and a build
 * whose round ended before it finished is dropped (see [CreateSwapProposalUseCase.build]); the quote screen opens
 * only on the quote whose deposit was built.
 */
class RequestSwapQuoteUseCase(
    private val navigationRouter: NavigationRouter,
    private val swapRepository: SwapAggregatorRepository,
    private val accountDataSource: AccountDataSource,
    private val createSwapProposal: CreateSwapProposalUseCase,
) {
    suspend fun requestExactInput(
        amount: BigDecimal,
        address: String,
        selectedAsset: SwapAsset,
        slippage: BigDecimal,
        canNavigateToSwapQuote: () -> Boolean
    ): TooManyNotesOutcome? =
        requestQuote(
            requestQuote = {
                swapRepository.requestExactInputQuote(
                    amount = amount,
                    address = address,
                    refundAddress = { accountDataSource.requestNextShieldedAddress() },
                    destinationAsset = selectedAsset,
                    slippage = slippage
                )
            },
            createProposal = true,
            canNavigateToSwapQuote = canNavigateToSwapQuote
        )

    /**
     * @param reviseAmount called with each successful quote, before its proposal is created. A non-null result is a
     * new [amount] to quote instead (Pay's Max, whose fill the provider fee pushes past what is spendable): the quote
     * is requested again for it, up to [maxRevisions] times. A null result keeps the quote, which proceeds as usual.
     * @param isRevisedQuoteAcceptable called with the last re-quoted successful quote, only after a revision. If it
     * returns false the request stops there: the quote is cleared, no proposal is created and nothing is navigated to
     * (the caller has already told the user why).
     * @param maxRevisions how many times the amount may be revised; the quote after the last one is only checked by
     * [isRevisedQuoteAcceptable]
     */
    suspend fun requestExactOutput(
        amount: BigDecimal,
        address: String,
        selectedAsset: SwapAsset,
        slippage: BigDecimal,
        canNavigateToSwapQuote: () -> Boolean,
        reviseAmount: suspend (SwapQuote) -> BigDecimal? = { null },
        isRevisedQuoteAcceptable: suspend (SwapQuote) -> Boolean = { true },
        maxRevisions: Int = 1
    ): TooManyNotesOutcome? {
        var requestedAmount = amount
        return requestQuote(
            requestQuote = {
                swapRepository.requestExactOutputQuote(
                    amount = requestedAmount,
                    address = address,
                    refundAddress = { accountDataSource.requestNextShieldedAddress() },
                    destinationAsset = selectedAsset,
                    slippage = slippage
                )
            },
            createProposal = true,
            canNavigateToSwapQuote = canNavigateToSwapQuote,
            reviseQuote = { quote -> reviseAmount(quote)?.also { requestedAmount = it } != null },
            isRevisedQuoteAcceptable = isRevisedQuoteAcceptable,
            maxRevisions = maxRevisions
        )
    }

    suspend fun requestFlexInputIntoZec(
        amount: BigDecimal,
        refundAddress: String,
        selectedAsset: SwapAsset,
        slippage: BigDecimal,
        canNavigateToSwapQuote: () -> Boolean
    ): TooManyNotesOutcome? =
        requestQuote(
            requestQuote = {
                swapRepository
                    .requestFlexInputIntoZec(
                        amount = amount,
                        refundAddress = refundAddress,
                        destinationAddress = { accountDataSource.requestNextShieldedAddress() },
                        originAsset = selectedAsset,
                        slippage = slippage
                    )
            },
            createProposal = false,
            canNavigateToSwapQuote = canNavigateToSwapQuote
        )

    private suspend fun requestQuote(
        requestQuote: suspend () -> Unit,
        createProposal: Boolean,
        canNavigateToSwapQuote: () -> Boolean,
        reviseQuote: suspend (SwapQuote) -> Boolean = { false },
        isRevisedQuoteAcceptable: suspend (SwapQuote) -> Boolean = { true },
        maxRevisions: Int = 1
    ): TooManyNotesOutcome? =
        withContext(Dispatchers.Default) {
            var round = 0L
            val requestRound: suspend () -> Unit = {
                requestQuote()
                round = swapRepository.round
            }
            requestRound()

            val (result, revisions) = reviseWhileOver(requestRound, reviseQuote, maxRevisions)
            if (revisions > 0 && result is SwapQuoteData.Success && !isRevisedQuoteAcceptable(result.quote)) {
                swapRepository.clearQuote()
                return@withContext null
            }

            val mismatchArgs = (result as? SwapQuoteData.Error)?.toMismatchArgs()
            if (mismatchArgs != null) {
                if (canNavigateToSwapQuote()) {
                    swapRepository.clearQuote()
                    navigationRouter.forward(mismatchArgs)
                }
                return@withContext null
            }

            if (result is SwapQuoteData.Success && createProposal) {
                when (val outcome = createSwapProposal.build(result.quote, swapRepository, round = round)) {
                    SwapProposalOutcome.Built -> Unit
                    SwapProposalOutcome.Failed, SwapProposalOutcome.Dropped -> return@withContext null
                    is SwapProposalOutcome.TooManyNotes -> return@withContext outcome.outcome
                }
            }

            if (canNavigateToSwapQuote()) {
                navigationRouter.forward(SwapQuoteArgs)
            }
            null
        }

    /**
     * The first quote, then, while [reviseQuote] asks for a new amount and fewer than [maxRevisions] revisions were
     * made, the quote for the revised amount. The quote after the last allowed revision is not offered for another one.
     *
     * @return the last quote result and the number of revisions made
     */
    private suspend fun reviseWhileOver(
        requestQuote: suspend () -> Unit,
        reviseQuote: suspend (SwapQuote) -> Boolean,
        maxRevisions: Int
    ): Pair<SwapQuoteData?, Int> {
        var result = swapRepository.quote.first { it !in listOf(null, SwapQuoteData.Loading) }
        var revisions = 0
        while (result is SwapQuoteData.Success && revisions < maxRevisions && reviseQuote(result.quote)) {
            revisions++
            swapRepository.clearQuote()
            requestQuote()
            result = swapRepository.quote.first { it !in listOf(null, SwapQuoteData.Loading) }
        }
        return result to revisions
    }
}
