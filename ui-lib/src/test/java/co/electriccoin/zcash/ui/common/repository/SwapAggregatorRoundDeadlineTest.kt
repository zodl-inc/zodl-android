package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.ui.common.datasource.SwapQuoteTimeoutException
import co.electriccoin.zcash.ui.common.model.CompositeSwapAsset
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

/**
 * How [SwapAggregatorRepositoryImpl] ends a quote round around its 15 s deadline, as iOS's `SwapQuoteAggregator`
 * does: the first quote after the deadline ends the round, a slow source that ignores its cancellation cannot hold
 * it, and a payment, which only NEAR quotes, waits for NEAR alone however long it takes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapAggregatorRoundDeadlineTest {
    private val near = FakeSwapRepository(listOf(SwapProvider.NEAR))
    private val maya = FakeSwapRepository(listOf(SwapProvider.MAYA))

    /**
     * Past the 15 s mark without any quote, the first quote to arrive ends the round at once: NEAR offering one at
     * 20 s settles Maya, still loading, as a timeout instead of waiting for it.
     */
    @Test
    fun theFirstQuoteAfterTheDeadlineEndsTheRound() =
        runTest {
            val timed = timedAggregator()
            timed.requestExactInputQuote(
                amount = BigDecimal.ONE,
                address = "address",
                refundAddress = { "refund" },
                destinationAsset = CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
                slippage = TWO
            )
            advanceTimeBy(20.seconds)
            runCurrent()
            assertEquals(SwapQuoteData.Loading, timed.quote.first())

            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.NEAR))
            runCurrent()

            assertEquals(SwapProvider.NEAR, assertIs<SwapQuoteData.Success>(timed.quote.first()).quote.provider)
            val mayaResult =
                timed.quotes
                    .first()
                    .orEmpty()
                    .filterIsInstance<SwapQuoteData.Error>()
                    .single()
            assertIs<SwapQuoteTimeoutException>(mayaResult.exception)
            assertEquals(1, maya.clearQuoteCallCount)
            timed.cancelScope()
        }

    /**
     * A slow source that ignores the cancellation, still loading after it was cleared and answering later, never
     * holds the round: NEAR's quote shows at the deadline, and the late, better answer changes nothing.
     */
    @Test
    fun aSlowSourceIgnoringCancellationDoesNotHoldTheRound() =
        runTest {
            val stubborn = IgnoringClearSource(maya)
            val timed =
                SwapAggregatorRepositoryImpl(
                    sources = listOf(near, stubborn),
                    scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job())
                )
            timed.requestExactInputQuote(
                amount = BigDecimal.ONE,
                address = "address",
                refundAddress = { "refund" },
                destinationAsset = CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
                slippage = TWO
            )
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.NEAR))
            advanceTimeBy(16.seconds)
            runCurrent()

            assertEquals(1, stubborn.clearQuoteCalls)
            assertEquals(SwapQuoteData.Loading, maya.quoteFlow.value)
            assertEquals(SwapProvider.NEAR, assertIs<SwapQuoteData.Success>(timed.quote.first()).quote.provider)

            maya.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "6", provider = SwapProvider.MAYA))
            runCurrent()

            assertEquals(SwapProvider.NEAR, assertIs<SwapQuoteData.Success>(timed.quote.first()).quote.provider)
            assertEquals(
                listOf(SwapProvider.NEAR),
                timed.quotes
                    .first()
                    .orEmpty()
                    .filterIsInstance<SwapQuoteData.Success>()
                    .map { it.quote.provider }
            )
            timed.cancelScope()
        }

    /**
     * A payment (exact output) asks NEAR alone: Maya is cleared and never asked, nothing cuts NEAR short however
     * long it takes, and the round, which gates Confirm, stays loading until NEAR's quote settles it.
     */
    @Test
    fun aPaymentAsksNearAloneAndWaitsForItsQuote() =
        runTest {
            val timed = timedAggregator()
            maya.quoteFlow.value =
                SwapQuoteData.Success(quote(amountOutFormatted = "999", provider = SwapProvider.MAYA))

            timed.requestExactOutputQuote(
                amount = BigDecimal.ONE,
                address = "address",
                refundAddress = { "refund" },
                destinationAsset = CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
                slippage = TWO
            )
            advanceTimeBy(60.seconds)
            runCurrent()

            assertEquals(listOf<SwapAsset>(nearBtc), near.requestedAssets)
            assertEquals(emptyList(), maya.requestedAssets)
            assertNull(maya.quoteFlow.value)
            assertEquals(0, near.clearQuoteCallCount)
            assertEquals(SwapQuoteData.Loading, timed.quote.first())

            val nearQuote = quote(amountOutFormatted = "1", provider = SwapProvider.NEAR)
            near.quoteFlow.value = SwapQuoteData.Success(nearQuote)

            assertEquals(SwapQuoteData.Success(nearQuote), timed.quote.first())
            assertEquals(listOf<SwapQuoteData>(SwapQuoteData.Success(nearQuote)), timed.quotes.first())
            timed.cancelScope()
        }

    private fun TestScope.timedAggregator(): SwapAggregatorRepositoryImpl =
        SwapAggregatorRepositoryImpl(
            sources = listOf(near, maya),
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job())
        )

    private fun SwapAggregatorRepositoryImpl.cancelScope() = scope.cancel()

    private val nearBtc = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")

    private val mayaBtc =
        SwapkitSwapAsset(
            provider = SwapProvider.MAYA,
            tokenTicker = "btc",
            tokenName = stringRes("BTC"),
            tokenIcon = imageRes(0),
            blockchain = SwapAssetTestFixture.blockchain("btc"),
            usdPrice = BigDecimal("100000"),
            assetId = "BTC.BTC",
            decimals = 8,
        )

    private fun quote(amountOutFormatted: String, provider: SwapProvider): SwapQuote =
        FakeSwapQuote(
            originAsset = SwapAssetTestFixture.zecAsset(),
            destinationAsset = SwapAssetTestFixture.asset(),
            mode = SwapMode.EXACT_INPUT,
            amountIn = BigDecimal.ONE,
            amountInFormatted = BigDecimal.ONE,
            amountOutFormatted = BigDecimal(amountOutFormatted),
            depositAddress = "deposit",
            destinationAddress = "destination",
            refundAddress = "refund",
            provider = provider
        )
}

private val TWO = BigDecimal("2")

/** [delegate] whose [clearQuote] is counted but changes nothing: a source that ignores its cancellation. */
private class IgnoringClearSource(
    private val delegate: FakeSwapRepository
) : SwapRepository by delegate {
    var clearQuoteCalls = 0
        private set

    override fun clearQuote() {
        clearQuoteCalls++
    }
}
