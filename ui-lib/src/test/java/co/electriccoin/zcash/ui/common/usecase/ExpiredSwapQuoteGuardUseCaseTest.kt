package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.SwapProposalStaleException
import co.electriccoin.zcash.ui.common.datasource.SwapQuoteExpiredException
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * A swap deposit is never signed or broadcast after its quote deadline, nor when it does not pay the quote
 * currently selected: the quote and every proposal are dropped and the user is sent back to the form to quote
 * again. Where the user lands is covered against the real router by [ExpiredSwapQuoteNavigationTest].
 */
class ExpiredSwapQuoteGuardUseCaseTest {
    private val navigateToError = mockk<NavigateToErrorUseCase>(relaxed = true)
    private val selectedQuote = MutableStateFlow<SwapQuoteData?>(null)
    private val swapRepository = mockk<SwapRepository>(relaxed = true) { every { quote } returns selectedQuote }
    private val createSwapProposal = mockk<CreateSwapProposalUseCase>(relaxed = true)
    private val guard =
        ExpiredSwapQuoteGuardUseCase(
            navigateToErrorUseCase = navigateToError,
            swapRepository = swapRepository,
            createSwapProposal = createSwapProposal,
        )

    @Test
    fun aSwapBeforeItsDeadlinePayingTheSelectedQuotePasses() =
        runTest {
            val quote = quote(deadline = Clock.System.now() + 10.minutes)
            selectedQuote.value = SwapQuoteData.Success(quote)

            assertFalse(guard(proposal(quote)))

            verify(exactly = 0) { swapRepository.clearQuote() }
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    @Test
    fun aSwapPastItsDeadlineIsStopped() =
        runTest {
            val quote = quote(deadline = Clock.System.now() - 1.minutes)
            selectedQuote.value = SwapQuoteData.Success(quote)

            assertTrue(guard(proposal(quote)))

            verify(exactly = 1) { swapRepository.clearQuote() }
            verify(exactly = 1) { createSwapProposal.clearProposals() }
            verify(exactly = 1) {
                navigateToError(match { (it as ErrorArgs.General).exception is SwapQuoteExpiredException }, any())
            }
        }

    /** The SDK would not start sending it any more by the time it is created. */
    @Test
    fun aSwapCountsAsExpired6MinutesBeforeItsDeadline() =
        runTest {
            val quote = quote(deadline = Clock.System.now() + 6.minutes)
            selectedQuote.value = SwapQuoteData.Success(quote)

            assertTrue(guard(proposal(quote)))

            verify(exactly = 1) {
                navigateToError(match { (it as ErrorArgs.General).exception is SwapQuoteExpiredException }, any())
            }
        }

    @Test
    fun aSwapJustBefore6MinutesToItsDeadlinePasses() =
        runTest {
            val quote = quote(deadline = Clock.System.now() + 6.minutes + 30.seconds)
            selectedQuote.value = SwapQuoteData.Success(quote)

            assertFalse(guard(proposal(quote)))
        }

    /** The proposal of the provider shown before another was picked is never signed under the new quote. */
    @Test
    fun aProposalOfAnotherProvidersQuoteIsStopped() =
        runTest {
            val nearQuote = quote(deadline = Clock.System.now() + 10.minutes)
            selectedQuote.value =
                SwapQuoteData.Success(
                    quote(deadline = Clock.System.now() + 10.minutes, provider = SwapProvider.MAYA, memo = "=:b:bc1")
                )

            assertTrue(guard(proposal(nearQuote)))

            verify(exactly = 1) { createSwapProposal.clearProposals() }
            verify(exactly = 1) {
                navigateToError(match { (it as ErrorArgs.General).exception is SwapProposalStaleException }, any())
            }
        }

    /** A shared deposit address tells swaps apart by the memo alone, so a different memo is a different quote. */
    @Test
    fun aProposalWithAnotherMemoDoesNotPayTheSelectedQuote() =
        runTest {
            val deadline = Clock.System.now() + 10.minutes
            val proposed = quote(deadline = deadline, provider = SwapProvider.MAYA, memo = "=:b:bc1old")
            selectedQuote.value =
                SwapQuoteData.Success(quote(deadline = deadline, provider = SwapProvider.MAYA, memo = "=:b:bc1new"))

            assertFalse(guard.paysSelectedQuote(proposal(proposed)))

            selectedQuote.value = SwapQuoteData.Success(proposed)
            assertTrue(guard.paysSelectedQuote(proposal(proposed)))
        }

    @Test
    fun aSwapProposalWithoutASelectedQuoteIsStale() =
        runTest {
            assertFalse(guard.paysSelectedQuote(proposal(quote(deadline = Clock.System.now() + 10.minutes))))
        }

    @Test
    fun aProposalThatIsNotASwapPasses() =
        runTest {
            assertFalse(guard(mockk<TransactionProposal>()))
            assertFalse(guard(null))
        }

    private fun quote(
        deadline: Instant,
        mode: SwapMode = SwapMode.EXACT_INPUT,
        provider: SwapProvider = SwapProvider.NEAR,
        memo: String? = null,
    ): SwapQuote =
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
            provider = provider,
            depositMemo = memo,
            deadline = deadline
        )

    private suspend fun proposal(quote: SwapQuote): SwapTransactionProposal =
        ExactInputSwapTransactionProposal(
            destination = WalletAddress.Unified.new(quote.depositAddress.address),
            amount = Zatoshi(100),
            memo = Memo(quote.depositMemo.orEmpty()),
            proposal = mockk<Proposal>(relaxed = true),
            quote = quote,
        )
}
