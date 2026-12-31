package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.screen.balances.breakdown.BalanceBreakdownArgs

class ViewTransactionsAfterSuccessfulProposalUseCase(
    private val keystoneProposalRepository: KeystoneProposalRepository,
    private val ledgerProposalPipeline: LedgerProposalPipeline,
    private val zashiProposalRepository: ZashiProposalRepository,
    private val navigationRouter: NavigationRouter,
    private val prefillSend: PrefillSendUseCase,
) {
    operator fun invoke() {
        clear()
        navigationRouter.backToRoot()
    }

    /** Clears the finished flow and opens the balances breakdown sheet over Home. */
    fun viewBalances() {
        clear()
        navigationRouter.replaceAll(BalanceBreakdownArgs)
    }

    private fun clear() {
        zashiProposalRepository.clear()
        keystoneProposalRepository.clear()
        ledgerProposalPipeline.clear()
        prefillSend.clear()
    }
}
