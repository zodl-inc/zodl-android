package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.repository.SwapRepository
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
 */
class RequestSwapQuoteUseCase(
    private val navigationRouter: NavigationRouter,
    private val swapRepository: SwapRepository,
    private val accountDataSource: AccountDataSource,
    private val createSwapProposal: CreateSwapProposalUseCase,
) {
    suspend fun requestExactInput(
        amount: BigDecimal,
        address: String,
        selectedAsset: SwapAsset,
        slippage: BigDecimal,
        canNavigateToSwapQuote: () -> Boolean
    ) {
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
    }

    suspend fun requestExactOutput(
        amount: BigDecimal,
        address: String,
        selectedAsset: SwapAsset,
        slippage: BigDecimal,
        canNavigateToSwapQuote: () -> Boolean
    ) {
        requestQuote(
            requestQuote = {
                swapRepository.requestExactOutputQuote(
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
    }

    suspend fun requestFlexInputIntoZec(
        amount: BigDecimal,
        refundAddress: String,
        selectedAsset: SwapAsset,
        slippage: BigDecimal,
        canNavigateToSwapQuote: () -> Boolean
    ) {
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
    }

    private suspend fun requestQuote(
        requestQuote: suspend () -> Unit,
        createProposal: Boolean,
        canNavigateToSwapQuote: () -> Boolean
    ) = withContext(Dispatchers.Default) {
        requestQuote()

        val result = swapRepository.quote.first { it !in listOf(null, SwapQuoteData.Loading) }

        val mismatchArgs = (result as? SwapQuoteData.Error)?.toMismatchArgs()
        if (mismatchArgs != null) {
            if (canNavigateToSwapQuote()) {
                swapRepository.clearQuote()
                navigationRouter.forward(mismatchArgs)
            }
            return@withContext
        }

        if (result is SwapQuoteData.Success && createProposal && !createSwapProposal(result.quote, swapRepository)) {
            return@withContext
        }

        if (canNavigateToSwapQuote()) {
            navigationRouter.forward(SwapQuoteArgs)
        }
    }
}
