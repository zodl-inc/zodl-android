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
    fun popsTheScreenOnTopWhenNoRefundWarningIsOpen() {
        val block = capturedNavigation()

        assertEquals(NavigationCommand.Back, block(entryOf(SWAP_QUOTE_ROUTE_ID)))
        assertEquals(NavigationCommand.Back, block(null))
    }

    @Test
    fun popsTheRefundWarningTogetherWithTheQuoteSheetUnderIt() {
        val block = capturedNavigation()

        assertEquals(
            NavigationCommand.BackTo(SwapQuoteArgs::class, inclusive = true),
            block(entryOf(REFUND_WARNING_ROUTE_ID))
        )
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
