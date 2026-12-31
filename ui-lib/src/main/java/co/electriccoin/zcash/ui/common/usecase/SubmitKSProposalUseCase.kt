package co.electriccoin.zcash.ui.common.usecase

import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.transactionprogress.TransactionProgressArgs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SubmitKSProposalUseCase(
    private val keystoneProposalRepository: KeystoneProposalRepository,
    private val navigationRouter: NavigationRouter,
    private val swapRepository: SwapRepository,
    private val preprocessSwapTransaction: PreprocessSwapTransactionUseCase,
    private val postprocessSwapTransaction: PostprocessSwapTransactionUseCase,
    private val prefillSend: PrefillSendUseCase,
    private val expiredSwapQuoteGuard: ExpiredSwapQuoteGuardUseCase,
) {
    @set:RestrictTo(RestrictTo.Scope.TESTS)
    @VisibleForTesting
    internal var scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    /**
     * Submit a prepared Keystone proposal and navigate to Transaction Progress screen, unless it is a swap
     * deposit whose quote expired while it was being signed or which no longer pays the selected quote (see
     * [ExpiredSwapQuoteGuardUseCase]).
     */
    suspend operator fun invoke() {
        val proposal = keystoneProposalRepository.getTransactionProposal()
        if (expiredSwapQuoteGuard(proposal)) return
        swapRepository.clear()
        submitKSProposal(proposal)
        navigationRouter.replace(TransactionProgressArgs)
    }

    private fun submitKSProposal(proposal: TransactionProposal) {
        scope.launch {
            try {
                val result =
                    keystoneProposalRepository.submit { txIds ->
                        if (proposal is SwapTransactionProposal) {
                            preprocessSwapTransaction(proposal, txIds)
                        }
                    }
                if (proposal is SwapTransactionProposal) {
                    postprocessSwapTransaction(proposal, result)
                }
            } catch (_: Exception) {
                // do nothing
            } finally {
                prefillSend.clear()
            }
        }
    }
}
