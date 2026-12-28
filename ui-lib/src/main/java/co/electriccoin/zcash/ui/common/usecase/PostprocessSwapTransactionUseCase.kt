package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import kotlinx.coroutines.yield

/**
 * Reports the sent deposits to the swap provider. It must not save the swap again: that replaces the whole record
 * from [PreprocessSwapTransactionUseCase] and would undo a status saved meanwhile by polling.
 */
class PostprocessSwapTransactionUseCase(
    private val swapRepository: SwapRepository,
) {
    suspend operator fun invoke(transactionProposal: SwapTransactionProposal, result: SubmitResult) {
        submitDepositTransactions(transactionProposal, result)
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
