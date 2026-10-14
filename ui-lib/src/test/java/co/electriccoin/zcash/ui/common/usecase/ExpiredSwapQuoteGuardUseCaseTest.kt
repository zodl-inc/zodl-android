package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.SwapQuoteExpiredException
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.pay.PayArgs
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * A swap deposit is never signed or broadcast after its quote deadline: the quote and every proposal are dropped
 * and the user is sent back to the form to quote again.
 */
class ExpiredSwapQuoteGuardUseCaseTest {
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val navigateToError = mockk<NavigateToErrorUseCase>(relaxed = true)
    private val swapRepository = mockk<SwapRepository>(relaxed = true)
    private val zashiProposalRepository = mockk<ZashiProposalRepository>(relaxed = true)
    private val keystoneProposalRepository = mockk<KeystoneProposalRepository>(relaxed = true)
    private val ledgerProposalPipeline = mockk<LedgerProposalPipeline>(relaxed = true)
    private val guard =
        ExpiredSwapQuoteGuardUseCase(
            navigationRouter = navigationRouter,
            navigateToErrorUseCase = navigateToError,
            swapRepository = swapRepository,
            zashiProposalRepository = zashiProposalRepository,
            keystoneProposalRepository = keystoneProposalRepository,
            ledgerProposalPipeline = ledgerProposalPipeline,
        )

    @Test
    fun aSwapBeforeItsDeadlinePasses() {
        assertFalse(guard(proposal(deadline = Clock.System.now() + 10.minutes)))

        verify(exactly = 0) { swapRepository.clearQuote() }
        verify(exactly = 0) { navigateToError(any(), any()) }
    }

    @Test
    fun aSwapPastItsDeadlineIsStoppedAndSentBackToTheSwapForm() {
        assertTrue(guard(proposal(deadline = Clock.System.now() - 1.minutes)))

        verify(exactly = 1) { swapRepository.clearQuote() }
        verify(exactly = 1) { zashiProposalRepository.clear() }
        verify(exactly = 1) { keystoneProposalRepository.clear() }
        verify(exactly = 1) { ledgerProposalPipeline.clear() }
        verify(exactly = 1) { navigationRouter.backTo(SwapArgs::class) }
        verify(exactly = 1) {
            navigateToError(match { (it as ErrorArgs.General).exception is SwapQuoteExpiredException }, any())
        }
    }

    @Test
    fun anExpiredPaymentIsSentBackToThePayForm() {
        assertTrue(guard(proposal(deadline = Clock.System.now() - 1.minutes, mode = SwapMode.EXACT_OUTPUT)))

        verify(exactly = 1) { navigationRouter.backTo(PayArgs::class) }
    }

    @Test
    fun aProposalThatIsNotASwapPasses() {
        assertFalse(guard(mockk<TransactionProposal>()))
        assertFalse(guard(null))
    }

    private fun proposal(
        deadline: Instant,
        mode: SwapMode = SwapMode.EXACT_INPUT
    ): SwapTransactionProposal {
        val quote =
            FakeSwapQuote(
                originAsset = SwapAssetTestFixture.zecAsset(),
                destinationAsset = SwapAssetTestFixture.asset(),
                mode = mode,
                amountIn = BigDecimal("100"),
                amountInFormatted = BigDecimal.ONE,
                amountOutFormatted = BigDecimal.ONE,
                depositAddress = "deposit",
                destinationAddress = "destination",
                refundAddress = "refund",
                deadline = deadline
            )
        return mockk { every { this@mockk.quote } returns quote }
    }
}
