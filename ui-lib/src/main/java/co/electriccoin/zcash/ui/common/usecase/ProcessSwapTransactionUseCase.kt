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
     * the deposit address) and the quote details its status lookup cannot echo. Such a record is saved only when
     * the deposit may have reached the network: a [SubmitResult.Error] created no transaction and a
     * [SubmitResult.Failure] had every transaction rejected by every server, so no funds moved and there is
     * nothing to track. A [SubmitResult.Partial] or [SubmitResult.GrpcFailure] is saved: some transaction was
     * accepted or is still being resubmitted, so the deposit may yet arrive. NEAR records keep the deposit
     * address as their key and leave those fields null.
     */
    private suspend fun saveSwapToMetadata(transactionProposal: SwapTransactionProposal, result: SubmitResult) {
        val quote = transactionProposal.quote
        val depositTxId = result.txIds.lastOrNull { it.isNotEmpty() }
        if (quote.provider.isDepositAddressShared && (depositTxId == null || result is SubmitResult.Failure)) {
            Twig.error { "Swap deposit was not broadcast, nothing to track for ${quote.provider}" }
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
