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
     * Saves the swap. A provider whose deposit address every swap shares is tracked by the deposit transaction
     * alone, so its record also keeps that transaction id (the last transaction of the proposal, the one paying
     * the deposit address), the quote details its status lookup cannot echo, the amount sent, the user's
     * destination address, the refund address the memo names, the USD values of both amounts at the quote's
     * prices, the provider's identifiers of both assets and the quoted amount received. Such a record is saved
     * whenever a deposit transaction id exists: only a [SubmitResult.Error], which created no transaction, or a
     * result without any transaction id is skipped. A
     * [SubmitResult.Failure] is saved too: `toSubmitResult` in `ProposalDataSource` returns it for transactions that
     * were created and submitted but that no server accepted, and nothing here rules out that such a deposit still
     * reaches the chain, so the record keeps it trackable. NEAR records keep the deposit address as their key and
     * leave those fields null.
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
