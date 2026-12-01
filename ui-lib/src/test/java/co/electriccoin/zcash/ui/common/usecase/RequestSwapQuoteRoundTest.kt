package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.screen.swap.quote.SwapQuoteArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertNull

/**
 * [RequestSwapQuoteUseCase] builds the deposit for the round of the last quote request it sent, read right after that
 * request, so a build whose round has ended is dropped ([SwapProposalOutcome.Dropped]) rather than shown.
 */
class RequestSwapQuoteRoundTest {
    private val zec = SwapAssetTestFixture.zecAsset()
    private val btc = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")
    private var currentRound = 0L
    private val quoteFlow = MutableStateFlow<SwapQuoteData?>(null)
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val createSwapProposal =
        mockk<CreateSwapProposalUseCase> {
            coEvery { build(any(), any(), any(), any()) } returns SwapProposalOutcome.Built
        }
    private val swapRepository =
        mockk<SwapAggregatorRepository>(relaxed = true) {
            every { round } answers { currentRound }
            every { quote } returns quoteFlow
            every { requestExactInputQuote(any(), any(), any(), any(), any()) } answers {
                newRound(SwapMode.EXACT_INPUT)
            }
            every { requestExactOutputQuote(any(), any(), any(), any(), any()) } answers {
                newRound(SwapMode.EXACT_OUTPUT)
            }
            every { clearQuote() } answers {
                currentRound++
                quoteFlow.value = null
            }
        }
    private val useCase =
        RequestSwapQuoteUseCase(
            navigationRouter = navigationRouter,
            swapRepository = swapRepository,
            accountDataSource = mockk(relaxed = true),
            createSwapProposal = createSwapProposal,
        )

    @Test
    fun theDepositIsBuiltForTheRoundOfTheRequest() =
        runBlocking<Unit> {
            useCase.requestExactInput(BigDecimal.ONE, "destination", btc, BigDecimal("2")) { true }

            coVerify(exactly = 1) { createSwapProposal.build(any(), swapRepository, false, 1L) }
        }

    /**
     * Max's revision clears the quote and requests it again, each starting a round: the deposit is built for the
     * round of the revised request, even when yet another round starts before the build, which then drops it.
     */
    @Test
    fun aRevisedRequestBuildsForItsOwnRound() =
        runBlocking<Unit> {
            useCase.requestExactOutput(
                amount = BigDecimal.ONE,
                address = "destination",
                selectedAsset = btc,
                slippage = BigDecimal("2"),
                canNavigateToSwapQuote = { true },
                reviseAmount = { BigDecimal("0.9") },
                isRevisedQuoteAcceptable = {
                    currentRound++
                    true
                }
            )

            coVerify(exactly = 1) { createSwapProposal.build(any(), swapRepository, false, REVISED_ROUND) }
        }

    @Test
    fun aDroppedBuildNavigatesNowhere() =
        runBlocking {
            coEvery { createSwapProposal.build(any(), any(), any(), any()) } returns SwapProposalOutcome.Dropped

            assertNull(useCase.requestExactInput(BigDecimal.ONE, "destination", btc, BigDecimal("2")) { true })

            verify(exactly = 0) { navigationRouter.forward(SwapQuoteArgs) }
            verify(exactly = 0) { navigationRouter.forward(*anyVararg()) }
        }

    private fun newRound(mode: SwapMode) {
        currentRound++
        quoteFlow.value =
            SwapQuoteData.Success(
                FakeSwapQuote(
                    originAsset = zec,
                    destinationAsset = btc,
                    mode = mode,
                    amountIn = BigDecimal("100"),
                    amountInFormatted = BigDecimal.ONE,
                    amountOutFormatted = BigDecimal.ONE,
                    depositAddress = "deposit",
                    destinationAddress = "destination",
                    refundAddress = "refund"
                )
            )
    }

    private companion object {
        /** The first request, the revision's clearing of the quote, then the revised request. */
        const val REVISED_ROUND = 3L
    }
}
