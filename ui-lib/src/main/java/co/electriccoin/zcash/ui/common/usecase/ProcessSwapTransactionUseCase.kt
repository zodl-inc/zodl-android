package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.datasource.SwapTrackingMetadata
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import kotlinx.coroutines.yield
import kotlin.time.toJavaInstant

class ProcessSwapTransactionUseCase(
    private val metadataRepository: MetadataRepository,
    private val swapRepository: SwapRepository,
    // private val ephemeralAddressRepository: EphemeralAddressRepository,
) {
    suspend operator fun invoke(transactionProposal: SwapTransactionProposal, result: SubmitResult) {
        saveSwapToMetadata(transactionProposal, result)
        // invalidateEphemeralAddress(result)
        submitDepositTransactions(transactionProposal, result)
    }

    // private suspend fun invalidateEphemeralAddress(result: SubmitResult) {
    //     when (result) {
    //         is SubmitResult.Failure,
    //         is SubmitResult.GrpcFailure,
    //         is SubmitResult.Success -> ephemeralAddressRepository.invalidate()
    //
    //         is SubmitResult.Partial -> {
    //             // do nothing
    //         }
    //     }
    // }

    /**
     * Saves the swap. A shared-deposit-address provider's record is keyed by the deposit transaction id and also keeps
     * the quote details `/track` cannot echo; it is saved even on a [SubmitResult.Failure], since such a deposit may
     * still reach the chain, and skipped only when no transaction id exists.
     */
    private suspend fun saveSwapToMetadata(transactionProposal: SwapTransactionProposal, result: SubmitResult) {
        val quote = transactionProposal.quote
        val depositTxId = result.txIds.lastOrNull { it.isNotEmpty() }
        if (quote.provider.isDepositAddressShared && (depositTxId == null || result is SubmitResult.Error)) {
            Twig.error { "Swap deposit was not created, nothing to track for ${quote.provider}" }
            return
        }
        metadataRepository.markTxAsSwap(
            depositAddress = transactionProposal.destination.address,
            provider = transactionProposal.quote.provider.value,
            totalFees = transactionProposal.totalFees,
            totalFeesUsd = transactionProposal.totalFeesUsd,
            amountOutFormatted = transactionProposal.quote.amountOutFormatted,
            origin = transactionProposal.quote.originAsset,
            destination = transactionProposal.quote.destinationAsset,
            mode = transactionProposal.quote.mode,
            status = SwapStatus.PENDING,
            tracking =
                if (quote.provider.isDepositAddressShared) {
                    SwapTrackingMetadata(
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
                    SwapTrackingMetadata()
                }
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun submitDepositTransactions(transactionProposal: SwapTransactionProposal, result: SubmitResult) {
        suspend fun submit(txId: String, transactionProposal: SwapTransactionProposal) {
            try {
                swapRepository.submitDepositTransaction(
                    txId = txId,
                    transactionProposal = transactionProposal
                )
            } catch (e: Exception) {
                Twig.error(e) { "Unable to submit deposit transaction" }
            }
        }

        result.txIds
            .filter { it.isNotEmpty() }
            .forEach {
                submit(it, transactionProposal)
                yield()
            }
    }
}
