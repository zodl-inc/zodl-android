package co.electriccoin.zcash.ui.common.usecase

import androidx.navigation.NavBackStackEntry
import androidx.navigation.serialization.generateHashCode
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.provider.SignerCapabilitiesProvider
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import co.electriccoin.zcash.ui.screen.swap.orconfirmation.ORSwapConfirmationArgs
import co.electriccoin.zcash.ui.screen.swap.quote.SwapQuoteArgs
import co.electriccoin.zcash.ui.screen.swap.refundwarning.SwapRefundWarningArgs
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [CancelSwapQuoteUseCase] tears down a pending swap quote: it clears every proposal repository and
 * the cached quote, then pops the quote screen — and must do so in that order (clear state before
 * navigating away). With the refund warning open over the quote sheet, both are popped.
 */
class CancelSwapQuoteUseCaseTest {
    private val swapRepository = mockk<SwapRepository>(relaxed = true)
    private val zashiProposalRepository = mockk<ZashiProposalRepository>(relaxed = true)
    private val keystoneProposalRepository = mockk<KeystoneProposalRepository>(relaxed = true)
    private val ledgerProposalPipeline = mockk<LedgerProposalPipeline>(relaxed = true)
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val signerCapabilitiesProvider = mockk<SignerCapabilitiesProvider>(relaxed = true)
    private val useCase =
        CancelSwapQuoteUseCase(
            swapRepository = swapRepository,
            zashiProposalRepository = zashiProposalRepository,
            keystoneProposalRepository = keystoneProposalRepository,
            ledgerProposalPipeline = ledgerProposalPipeline,
            navigationRouter = navigationRouter,
            signerCapabilitiesProvider = signerCapabilitiesProvider
        )

    @Test
    fun clearsProposalsAndQuoteThenNavigatesBack() {
        useCase()

        verify(exactly = 1) { zashiProposalRepository.clear() }
        verify(exactly = 1) { keystoneProposalRepository.clear() }
        verify(exactly = 1) { ledgerProposalPipeline.clear() }
        verify(exactly = 1) { swapRepository.clearQuote() }
        verify(exactly = 1) { signerCapabilitiesProvider.endFlow() }
        verify(exactly = 1) { navigationRouter.custom(any()) }
        verify(exactly = 0) { navigationRouter.back() }

        // State is torn down before the screen is popped.
        verifyOrder {
            zashiProposalRepository.clear()
            keystoneProposalRepository.clear()
            ledgerProposalPipeline.clear()
            swapRepository.clearQuote()
            navigationRouter.custom(any())
        }
    }

    @Test
    fun popsTheOnRampConfirmationOnTop() {
        val block = capturedNavigation()

        assertEquals(NavigationCommand.Back, block(entryOf(OR_SWAP_CONFIRMATION_ROUTE_ID)))
    }

    /**
     * The quote sheet on top, the refund warning or another sheet above it (such as the Ledger sign sheet, whose
     * route lives in feature-ledger), and no entry at all, all pop the quote sheet with whatever is above it.
     */
    @Test
    fun popsTheQuoteSheetWithEverySheetAboveIt() {
        val block = capturedNavigation()

        listOf(
            entryOf(SWAP_QUOTE_ROUTE_ID),
            entryOf(REFUND_WARNING_ROUTE_ID),
            entryOf(OTHER_SHEET_ROUTE_ID),
            null
        ).forEach { entry -> assertEquals(POP_QUOTE_SHEET, block(entry)) }
    }

    /**
     * A second call after the quote sheet was popped, the swap form now on top, sends the same pop of the quote
     * sheet, which finds no quote sheet on the back stack and leaves the form in place; it never sends a plain Back.
     */
    @Test
    fun aSecondCallOnceTheQuoteHasLeftNeverPopsTheSwapForm() {
        val block = capturedNavigation()

        assertEquals(POP_QUOTE_SHEET, block(entryOf(SWAP_FORM_ROUTE_ID)))
    }

    private fun capturedNavigation(): (NavBackStackEntry?) -> NavigationCommand? {
        val block = slot<(NavBackStackEntry?) -> NavigationCommand?>()
        every { navigationRouter.custom(capture(block)) } returns Unit
        useCase()
        return block.captured
    }

    private fun entryOf(routeId: Int) = mockk<NavBackStackEntry> { every { destination.id } returns routeId }
}

private val SWAP_QUOTE_ROUTE_ID = SwapQuoteArgs.serializer().generateHashCode()

private val REFUND_WARNING_ROUTE_ID = SwapRefundWarningArgs.serializer().generateHashCode()

private val OR_SWAP_CONFIRMATION_ROUTE_ID = ORSwapConfirmationArgs.serializer().generateHashCode()

private val SWAP_FORM_ROUTE_ID = SwapArgs.serializer().generateHashCode()

private val OTHER_SHEET_ROUTE_ID = SWAP_QUOTE_ROUTE_ID + 1

private val POP_QUOTE_SHEET = NavigationCommand.BackTo(SwapQuoteArgs::class, inclusive = true)
