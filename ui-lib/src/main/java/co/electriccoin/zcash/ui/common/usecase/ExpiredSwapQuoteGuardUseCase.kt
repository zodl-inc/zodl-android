package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.SwapQuoteExpiredException
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.pay.PayArgs
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import kotlin.time.Clock

/**
 * Stops a swap deposit whose quote deadline has passed before it is signed or broadcast: the provider would no
 * longer honour it. Checked when the deposit is confirmed and again right before it is broadcast.
 */
class ExpiredSwapQuoteGuardUseCase(
    private val navigationRouter: NavigationRouter,
    private val navigateToErrorUseCase: NavigateToErrorUseCase,
    private val swapRepository: SwapRepository,
    private val zashiProposalRepository: ZashiProposalRepository,
    private val keystoneProposalRepository: KeystoneProposalRepository,
    private val ledgerProposalPipeline: LedgerProposalPipeline,
) {
    /**
     * Returns true when [proposal] is a swap deposit whose quote has expired. The quote and every proposal are
     * then dropped, the user is taken back to the swap or pay form, which keeps what they entered, and told
     * the quote is no longer available, so confirming again requests a new one.
     */
    operator fun invoke(proposal: TransactionProposal?): Boolean {
        val quote = (proposal as? SwapTransactionProposal)?.quote
        val isExpired = quote != null && Clock.System.now() >= quote.deadline
        if (quote == null || !isExpired) return false
        zashiProposalRepository.clear()
        keystoneProposalRepository.clear()
        ledgerProposalPipeline.clear()
        swapRepository.clearQuote()
        navigationRouter.backTo(if (quote.mode == SwapMode.EXACT_OUTPUT) PayArgs::class else SwapArgs::class)
        navigateToErrorUseCase(ErrorArgs.General(SwapQuoteExpiredException()))
        return true
    }
}
