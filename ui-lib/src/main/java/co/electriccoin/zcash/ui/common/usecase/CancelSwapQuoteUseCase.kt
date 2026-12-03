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

class CancelSwapQuoteUseCase(
    private val swapRepository: SwapRepository,
    private val zashiProposalRepository: ZashiProposalRepository,
    private val keystoneProposalRepository: KeystoneProposalRepository,
    private val ledgerProposalPipeline: LedgerProposalPipeline,
    private val navigationRouter: NavigationRouter,
    private val signerCapabilitiesProvider: SignerCapabilitiesProvider,
) {
    /**
     * Clears the proposals and the quote, then leaves the quote, decided against the live back stack. The on-ramp
     * confirmation screen, which already replaced the quote sheet, is popped. In every other case the quote sheet is
     * popped together with any sheet above it, such as the refund warning or the Ledger sign sheet, so an expired
     * quote never leaves a dead sheet on screen. Once the quote sheet has left the back stack that pop does nothing,
     * so a second call, such as the sheet's dismiss reported twice, never pops the swap form under it.
     */
    operator fun invoke() {
        zashiProposalRepository.clear()
        keystoneProposalRepository.clear()
        ledgerProposalPipeline.clear()
        signerCapabilitiesProvider.endFlow()
        swapRepository.clearQuote()
        navigationRouter.custom { current ->
            if (current?.destination?.hasRoute(ORSwapConfirmationArgs::class) == true) {
                NavigationCommand.Back
            } else {
                NavigationCommand.BackTo(SwapQuoteArgs::class, inclusive = true)
            }
        }
    }
}
