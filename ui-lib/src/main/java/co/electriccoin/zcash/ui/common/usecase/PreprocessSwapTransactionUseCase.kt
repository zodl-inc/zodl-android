package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.datasource.MarkTxAsSwapParams
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaInstant

/**
 * Saves the swap record of a deposit that is created and stored but not sent yet, so the deposit is still known as a
 * swap when the app is killed while sending.
 */
class PreprocessSwapTransactionUseCase(
    private val metadataRepository: MetadataRepository,
) {
    /**
     * Never stops the deposit from being sent: a failed save is only logged, and the wait for it ends after
     * [SAVE_TIMEOUT]. A save that takes longer still finishes in the repository's own scope. Only the cancellation of
     * the caller is rethrown.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend operator fun invoke(transactionProposal: SwapTransactionProposal, txIds: List<String>) {
        try {
            withTimeoutOrNull(SAVE_TIMEOUT) {
                saveSwapToMetadata(transactionProposal, txIds)
            } ?: Twig.error { "Saving the swap takes too long, sending the deposit without waiting for it" }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Twig.error(e) { "Unable to save the swap before sending its deposit" }
        }
    }

    /**
     * A shared-deposit-address provider's record is keyed by the deposit transaction id and also keeps the quote
     * details `/track` cannot echo; it is skipped only when no transaction id exists. The repository logs a save it
     * reports as failed.
     */
    private suspend fun saveSwapToMetadata(transactionProposal: SwapTransactionProposal, txIds: List<String>) {
        val quote = transactionProposal.quote
        val depositTxId = txIds.lastOrNull { it.isNotEmpty() }
        if (quote.provider.isDepositAddressShared && depositTxId == null) {
            Twig.error { "Swap deposit was not created, nothing to track for ${quote.provider}" }
            return
        }
        val params =
            MarkTxAsSwapParams(
                depositAddress = transactionProposal.destination.address,
                provider = quote.provider.value,
                origin = quote.originAsset,
                destination = quote.destinationAsset,
                totalFees = transactionProposal.totalFees,
                totalFeesUsd = transactionProposal.totalFeesUsd,
                amountOutFormatted = quote.amountOutFormatted,
                mode = quote.mode,
                status = SwapStatus.PENDING,
            )
        metadataRepository.markTxAsSwap(
            if (quote.provider.isDepositAddressShared) {
                params.copy(
                    depositTxId = depositTxId,
                    chainId = quote.trackingChainId,
                    swapId = quote.swapId,
                    slippage = quote.slippage,
                    deadline = quote.deadline.toJavaInstant(),
                    affiliateFee = quote.affiliateFee,
                    amountInFormatted = quote.amountInFormatted,
                    destinationAddress = quote.destinationAddress.address,
                    refundAddress = quote.refundAddress.address,
                    amountInUsd = quote.amountInUsd,
                    amountOutUsd = quote.amountOutUsd,
                    originAssetId = quote.originAsset.assetId,
                    destinationAssetId = quote.destinationAsset.assetId,
                    quotedAmountOutFormatted = quote.amountOutFormatted,
                )
            } else {
                params
            }
        )
    }
}

private val SAVE_TIMEOUT = 5.seconds
