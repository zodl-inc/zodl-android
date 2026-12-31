package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.common.datasource.SwapProposalStaleException
import co.electriccoin.zcash.ui.common.datasource.SwapQuoteExpiredException
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.pays
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.pay.PayArgs
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import kotlinx.coroutines.flow.first
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

/**
 * Stops a swap deposit the provider would no longer honour before it is signed or broadcast: one whose quote
 * deadline has passed or is too close ([LAST_CONFIRMATION_BEFORE_DEADLINE]), or one that does not pay the quote
 * currently selected, such as the proposal of the provider shown before the user picked another. Checked when the
 * deposit is confirmed and again right before it is broadcast.
 */
class ExpiredSwapQuoteGuardUseCase(
    private val navigateToErrorUseCase: NavigateToErrorUseCase,
    private val swapRepository: SwapRepository,
    private val createSwapProposal: CreateSwapProposalUseCase,
) {
    /**
     * Returns true when [proposal] is a swap deposit whose quote has expired or which does not pay the selected
     * quote. The quote and every proposal are then dropped, the user is taken back to the swap or pay form, which
     * keeps what they entered, and told why, so confirming again requests a new quote. Closing every screen above
     * the form and showing the error is one navigation command: sent as two, the router drops the second while the
     * navigator is still busy with the first, and the user lands on the form with no error shown.
     */
    suspend operator fun invoke(proposal: TransactionProposal?): Boolean {
        val swapProposal = proposal as? SwapTransactionProposal ?: return false
        val error = rejection(swapProposal)
        if (error != null) {
            val mode = swapProposal.quote.mode
            createSwapProposal.clearProposals()
            swapRepository.clearQuote()
            val form = if (mode == SwapMode.EXACT_OUTPUT) PayArgs::class else SwapArgs::class
            navigateToErrorUseCase(ErrorArgs.General(error)) { route ->
                custom { NavigationCommand.ReplaceFrom(form, listOf(route), inclusive = false) }
            }
        }
        return error != null
    }

    private suspend fun rejection(proposal: SwapTransactionProposal): Exception? =
        when {
            isTooLateToSend(proposal) -> SwapQuoteExpiredException(proposal.quote.mode)
            !paysSelectedQuote(proposal) -> SwapProposalStaleException(proposal.quote.mode)
            else -> null
        }

    private fun isTooLateToSend(proposal: SwapTransactionProposal): Boolean =
        Clock.System.now() >= proposal.quote.deadline - LAST_CONFIRMATION_BEFORE_DEADLINE

    /** Whether [proposal] pays the quote currently selected; false while no quote is selected. */
    suspend fun paysSelectedQuote(proposal: SwapTransactionProposal): Boolean {
        val selected = swapRepository.quote.first() as? SwapQuoteData.Success ?: return false
        return proposal.pays(selected.quote)
    }
}

/**
 * How long before its quote's deadline a deposit already counts as expired. The SDK does not start sending in the last
 * 5 minutes, and creating the transaction gets one more. A deposit confirmed later would lock its funds until the
 * transaction expires and never be sent.
 */
private val LAST_CONFIRMATION_BEFORE_DEADLINE = 6.minutes
