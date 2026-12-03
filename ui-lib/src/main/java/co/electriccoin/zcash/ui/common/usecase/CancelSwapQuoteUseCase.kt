package co.electriccoin.zcash.ui.common.usecase

import androidx.navigation.NavDestination.Companion.hasRoute
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.provider.SignerCapabilitiesProvider
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.screen.swap.orconfirmation.ORSwapConfirmationArgs
import co.electriccoin.zcash.ui.screen.swap.quote.SwapQuoteArgs
import co.electriccoin.zcash.ui.screen.swap.refundwarning.SwapRefundWarningArgs

class CancelSwapQuoteUseCase(
    private val swapRepository: SwapRepository,
    private val zashiProposalRepository: ZashiProposalRepository,
    private val keystoneProposalRepository: KeystoneProposalRepository,
    private val ledgerProposalPipeline: LedgerProposalPipeline,
    private val navigationRouter: NavigationRouter,
    private val signerCapabilitiesProvider: SignerCapabilitiesProvider,
) {
    /**
     * Clears the proposals and the quote, then leaves the quote. The step back is decided against the live back
     * stack: when the refund warning raised by the quote sheet's Confirm is on top, it is popped together with the
     * quote sheet under it, so an expired quote never leaves the user on a dead quote sheet; the quote sheet or the
     * on-ramp confirmation on top is popped; anything else means the quote already left, so a second call, such as
     * the sheet's dismiss reported twice, never pops the swap form under it.
     */
    operator fun invoke() {
        zashiProposalRepository.clear()
        keystoneProposalRepository.clear()
        ledgerProposalPipeline.clear()
        signerCapabilitiesProvider.endFlow()
        swapRepository.clearQuote()
        navigationRouter.custom { current ->
            val destination = current?.destination
            when {
                destination == null -> {
                    null
                }

                destination.hasRoute(SwapRefundWarningArgs::class) -> {
                    NavigationCommand.BackTo(SwapQuoteArgs::class, inclusive = true)
                }

                destination.hasRoute(SwapQuoteArgs::class) ||
                    destination.hasRoute(ORSwapConfirmationArgs::class) -> {
                    NavigationCommand.Back
                }

                else -> {
                    null
                }
            }
        }
    }
}
