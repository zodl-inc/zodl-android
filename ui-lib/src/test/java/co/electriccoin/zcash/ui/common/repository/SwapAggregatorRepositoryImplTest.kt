package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.ui.common.datasource.GiftCardAddressNotAllowedException
import co.electriccoin.zcash.ui.common.datasource.QuoteLowAmountException
import co.electriccoin.zcash.ui.common.datasource.SwapAddressRejectedException
import co.electriccoin.zcash.ui.common.datasource.SwapPairUnsupportedException
import co.electriccoin.zcash.ui.common.datasource.SwapQuoteTimeoutException
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.CompositeSwapAsset
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchType
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.near.ErrorDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.common.provider.ResponseWithNearErrorException
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

/**
 * [SwapAggregatorRepositoryImpl.quote] must only settle once every provider participating in the
 * current round is terminal (Success or Error) — never pick a winner while a sibling is still
 * [SwapQuoteData.Loading]. [FakeSwapRepository] stands in for the quote sources (NEAR, SwapKit) so
 * each source's results can be driven independently and deterministically (an
 * [UnconfinedTestDispatcher]-backed scope, injected at construction — see
 * [SwapAggregatorRepositoryImpl]'s `scope` KDoc for why it must be a constructor param here rather
 * than the mutable-var seam [SwapRepositoryImpl] uses).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapAggregatorRepositoryImplTest {
    private val testScope = CoroutineScope(UnconfinedTestDispatcher())

    private val near = FakeSwapRepository(listOf(SwapProvider.NEAR))
    private val maya = FakeSwapRepository(listOf(SwapProvider.MAYA))

    private val aggregator = SwapAggregatorRepositoryImpl(sources = listOf(near, maya), scope = testScope)

    @AfterTest
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun quoteIsNullWhenNoProviderIsActive() =
        runTest {
            assertNull(aggregator.quote.first())
        }

    /** Maya answers first while NEAR is still in flight; the aggregate resolves only once NEAR also settles. */
    @Test
    fun quoteStaysLoadingWhileAnyActiveProviderIsStillLoadingEvenAfterAnotherSucceeded() =
        runTest {
            near.quoteFlow.value = SwapQuoteData.Loading
            maya.quoteFlow.value = SwapQuoteData.Loading
            assertEquals(SwapQuoteData.Loading, aggregator.quote.first())

            maya.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.MAYA))
            assertEquals(SwapQuoteData.Loading, aggregator.quote.first())

            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "10", provider = SwapProvider.NEAR))
            val settled = assertIs<SwapQuoteData.Success>(aggregator.quote.first())
            assertEquals(SwapProvider.NEAR, settled.quote.provider)
        }

    @Test
    fun selectProviderOverridesTheAutoSelectionOnlyAmongSettledSuccesses() =
        runTest {
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "10", provider = SwapProvider.NEAR))
            maya.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.MAYA))

            aggregator.selectProvider(SwapProvider.MAYA)

            val settled = assertIs<SwapQuoteData.Success>(aggregator.quote.first())
            assertEquals(SwapProvider.MAYA, settled.quote.provider)
        }

    /**
     * A quote whose deposit could not be built is dropped from its round: the comparison no longer lists it, the
     * selection that named it is reset and the best remaining quote is selected.
     */
    @Test
    fun aDroppedQuoteLeavesTheRoundAndItsSelection() =
        runTest {
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.NEAR))
            maya.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "10", provider = SwapProvider.MAYA))
            aggregator.selectProvider(SwapProvider.MAYA)

            assertEquals(true, aggregator.dropQuote(SwapProvider.MAYA, aggregator.round))

            val settled = assertIs<SwapQuoteData.Success>(aggregator.quote.first())
            assertEquals(SwapProvider.NEAR, settled.quote.provider)
            assertEquals(
                listOf(SwapProvider.NEAR),
                aggregator.quotes
                    .first()
                    .orEmpty()
                    .map { (it as SwapQuoteData.Success).quote.provider }
            )
            assertEquals(false, aggregator.dropQuote(SwapProvider.MAYA, aggregator.round))
        }

    /**
     * A provider without a quote in the round, such as one that answered with an error, has nothing to drop: the
     * drop reports false, so a fallback chain ends instead of trying that provider again.
     */
    @Test
    fun aProviderWithoutAQuoteInTheRoundIsNotDropped() =
        runTest {
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.NEAR))
            maya.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("maya"))

            assertEquals(false, aggregator.dropQuote(SwapProvider.MAYA, aggregator.round))
            assertEquals(false, aggregator.dropQuote(SwapProvider.FLASHNET, aggregator.round))
            val settled = assertIs<SwapQuoteData.Success>(aggregator.quote.first())
            assertEquals(SwapProvider.NEAR, settled.quote.provider)
        }

    /** The last quote of a round is never dropped, so no fallback leaves another provider's error selected. */
    @Test
    fun theLastQuoteOfARoundIsNotDropped() =
        runTest {
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.NEAR))
            maya.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("maya"))

            assertEquals(false, aggregator.dropQuote(SwapProvider.NEAR, aggregator.round))
            val settled = assertIs<SwapQuoteData.Success>(aggregator.quote.first())
            assertEquals(SwapProvider.NEAR, settled.quote.provider)
        }

    /**
     * Clearing the quote clears the sources one after another, from another thread than the one collecting: a
     * collector of every emission sees NEAR's quote, then nothing, and never SwapKit's error left on its own in
     * between.
     */
    @Test
    fun clearingTheQuoteNeverShowsAnotherSourcesLeftoverError() =
        runTest {
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.NEAR))
            maya.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("maya"))
            val emitted = Collections.synchronizedList(mutableListOf<SwapQuoteData?>())
            val collector = CoroutineScope(Dispatchers.Unconfined).launch { aggregator.quote.collect { emitted += it } }

            withContext(Dispatchers.Default) { aggregator.clearQuote() }
            collector.cancelAndJoin()

            assertEquals(2, emitted.size, "emitted $emitted")
            assertEquals(SwapProvider.NEAR, assertIs<SwapQuoteData.Success>(emitted.first()).quote.provider)
            assertNull(emitted.last())
        }

    /** A drop for a round that has ended changes nothing, and a new round lists every provider's quote again. */
    @Test
    fun aDropForAnEndedRoundIsIgnoredAndANewRoundForgetsTheDrops() =
        runTest {
            val endedRound = aggregator.round
            aggregator.dropQuote(SwapProvider.MAYA, endedRound)
            aggregator.requestExactInputQuote(
                amount = BigDecimal.ONE,
                address = "address",
                refundAddress = { "refund" },
                destinationAsset = CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
                slippage = BigDecimal("2")
            )
            maya.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "10", provider = SwapProvider.MAYA))
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.NEAR))

            assertEquals(false, aggregator.dropQuote(SwapProvider.MAYA, endedRound))
            val settled = assertIs<SwapQuoteData.Success>(aggregator.quote.first())
            assertEquals(SwapProvider.MAYA, settled.quote.provider)
        }

    @Test
    fun allErrorsSettleToAnErrorNotNullOrLoading() =
        runTest {
            near.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("near"))
            maya.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("maya"))

            assertIs<SwapQuoteData.Error>(aggregator.quote.first())
        }

    /**
     * A gift card link rejected by one provider must surface as that error, even when another provider returned a
     * quote for the same address and even when that provider was selected by the user.
     */
    @Test
    fun giftCardRejectionFromAnyProviderWinsOverEverySuccess() =
        runTest {
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "10", provider = SwapProvider.NEAR))
            maya.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, GiftCardAddressNotAllowedException())

            val settled = assertIs<SwapQuoteData.Error>(aggregator.quote.first())
            assertIs<GiftCardAddressNotAllowedException>(settled.exception)

            aggregator.selectProvider(SwapProvider.NEAR)

            val afterSelection = assertIs<SwapQuoteData.Error>(aggregator.quote.first())
            assertIs<GiftCardAddressNotAllowedException>(afterSelection.exception)
        }

    /**
     * A stale Maya Success from a previous round must be cleared, not left in place, when the requested asset is
     * a plain NEAR-only [co.electriccoin.zcash.ui.common.model.near.NearSwapAsset]; and a permanently null
     * (non-participating) Maya must not block settlement once NEAR resolves.
     */
    @Test
    fun providerNotSupportingTheAssetIsResetAndNeverBlocksSettlement() =
        runTest {
            maya.quoteFlow.value =
                SwapQuoteData.Success(quote(amountOutFormatted = "999", provider = SwapProvider.MAYA))

            val nearOnlyAsset = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")
            aggregator.requestExactInputQuote(
                amount = BigDecimal.ONE,
                address = "address",
                refundAddress = { "refund" },
                destinationAsset = nearOnlyAsset,
                slippage = BigDecimal("2")
            )

            assertNull(maya.quoteFlow.value)
            assertEquals(1, maya.clearQuoteCallCount)
            assertEquals(SwapQuoteData.Loading, aggregator.quote.first())

            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "1", provider = SwapProvider.NEAR))
            val settled = assertIs<SwapQuoteData.Success>(aggregator.quote.first())
            assertEquals(SwapProvider.NEAR, settled.quote.provider)
        }

    /** Every participating provider is Loading by the time the request returns, with no dispatch in between. */
    @Test
    fun exactInputFansOutSynchronously() {
        aggregator.requestExactInputQuote(
            amount = BigDecimal.ONE,
            address = "address",
            refundAddress = { "refund" },
            destinationAsset = CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
            slippage = BigDecimal("2")
        )

        assertEquals(SwapQuoteData.Loading, near.quoteFlow.value)
        assertEquals(SwapQuoteData.Loading, maya.quoteFlow.value)
    }

    /**
     * Only NEAR buys ZEC: a swap into ZEC never asks Maya, a stale Maya quote is cleared and cannot replay into
     * the new round.
     */
    @Test
    fun aSwapIntoZecAsksNearAloneAndNeverReplaysAStaleMayaQuote() =
        runTest {
            maya.quoteFlow.value =
                SwapQuoteData.Success(quote(amountOutFormatted = "999", provider = SwapProvider.MAYA))

            aggregator.requestFlexInputIntoZec(
                amount = BigDecimal.ONE,
                refundAddress = "refund",
                destinationAddress = { "destination" },
                originAsset = CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
                slippage = BigDecimal("2")
            )

            assertNull(maya.quoteFlow.value)
            assertEquals(SwapQuoteData.Loading, near.quoteFlow.value)
            assertEquals(SwapQuoteData.Loading, aggregator.quote.first())
        }

    /** An asset only Maya quotes cannot be bought with: the round settles to an error instead of hanging. */
    @Test
    fun aSwapIntoZecOfAMayaOnlyAssetSettlesToAnError() =
        runTest {
            aggregator.requestFlexInputIntoZec(
                amount = BigDecimal.ONE,
                refundAddress = "refund",
                destinationAddress = { "destination" },
                originAsset = CompositeSwapAsset(listOf(mayaBtc)),
                slippage = BigDecimal("2")
            )

            val settled = assertIs<SwapQuoteData.Error>(aggregator.quote.first())
            assertIs<SwapPairUnsupportedException>(settled.exception)
            assertEquals(SwapMode.FLEX_INPUT, settled.mode)
        }

    /** When no provider quotes the selected asset, the round settles to an error instead of hanging. */
    @Test
    fun anExactInputNoProviderServesSettlesToAnError() =
        runTest {
            val nearOnly =
                SwapAggregatorRepositoryImpl(sources = listOf(near), scope = testScope)

            nearOnly.requestExactInputQuote(
                amount = BigDecimal.ONE,
                address = "address",
                refundAddress = { "refund" },
                destinationAsset = CompositeSwapAsset(listOf(mayaBtc)),
                slippage = BigDecimal("2")
            )

            val settled = assertIs<SwapQuoteData.Error>(nearOnly.quote.first())
            assertIs<SwapPairUnsupportedException>(settled.exception)
            assertNull(near.quoteFlow.value)
        }

    /**
     * Without a success, a rejected quote is reported ahead of a generic error so the mismatch sheet shows, but never
     * ahead of an error the user can act on, and a rejected gift card link ahead of both, as iOS orders them.
     */
    @Test
    fun aMismatchIsReportedAheadOfGenericErrorsButNeverHidesAnActionableOne() =
        runTest {
            val mismatch =
                SwapQuoteData.Error(
                    SwapMode.EXACT_INPUT,
                    SwapQuoteMismatchException.Rejected(type = SwapQuoteMismatchType.REFUND_ADDRESS, message = "maya")
                )
            near.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("near"))
            maya.quoteFlow.value = mismatch

            assertIs<SwapQuoteMismatchException>(assertIs<SwapQuoteData.Error>(aggregator.quote.first()).exception)

            val nearMessage = nearError("Amount is too low for bridge, try at least 0.5")
            near.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, nearMessage)

            assertEquals(nearMessage, assertIs<SwapQuoteData.Error>(aggregator.quote.first()).exception)

            near.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, GiftCardAddressNotAllowedException())

            assertIs<GiftCardAddressNotAllowedException>(
                assertIs<SwapQuoteData.Error>(aggregator.quote.first()).exception
            )
        }

    /**
     * Without a success, an error the user can act on (an amount too low, a NEAR message) is reported ahead of a
     * generic one, whichever source answered first.
     */
    @Test
    fun anActionableErrorIsReportedAheadOfAGenericOne() =
        runTest {
            near.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("near"))
            maya.quoteFlow.value =
                SwapQuoteData.Error(
                    SwapMode.EXACT_INPUT,
                    QuoteLowAmountException(asset = mayaBtc, amount = null, amountFormatted = null)
                )

            assertIs<QuoteLowAmountException>(assertIs<SwapQuoteData.Error>(aggregator.quote.first()).exception)

            val nearMessage = nearError("Amount is too low for bridge, try at least 0.5")
            near.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, nearMessage)
            maya.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("maya"))

            assertEquals(nearMessage, assertIs<SwapQuoteData.Error>(aggregator.quote.first()).exception)

            near.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, nearError("Failed to get quote"))
            maya.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, SwapAddressRejectedException("invalid"))

            assertIs<SwapAddressRejectedException>(assertIs<SwapQuoteData.Error>(aggregator.quote.first()).exception)
        }

    private fun nearError(message: String): ResponseWithNearErrorException =
        mockk { every { error } returns ErrorDto(message = message, timestamp = "", path = "") }

    /** Each participating source gets the address source, and Loading is still set synchronously. */
    @Test
    fun exactInputHandsEverySourceTheAddressSource() {
        val source: SwapZecAddressSource = { "ua" }

        aggregator.requestExactInputQuote(
            amount = BigDecimal.ONE,
            address = "address",
            refundAddress = source,
            destinationAsset = CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
            slippage = BigDecimal("2")
        )

        assertEquals(source, near.lastZecAddress)
        assertEquals(source, maya.lastZecAddress)
    }

    /** Maya still loading 15 s in, once NEAR offered a quote, is settled as a timeout so NEAR's quote shows. */
    @Test
    fun aSlowProviderTimesOutOnceAnotherOfferedAQuote() =
        runTest {
            val timed = timedAggregator()
            timed.requestExactInputQuote(
                amount = BigDecimal.ONE,
                address = "address",
                refundAddress = { "refund" },
                destinationAsset = CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
                slippage = BigDecimal("2")
            )
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "1", provider = SwapProvider.NEAR))
            advanceTimeBy(14.seconds)
            runCurrent()
            assertEquals(SwapQuoteData.Loading, timed.quote.first())

            advanceTimeBy(2.seconds)
            runCurrent()

            val settled = assertIs<SwapQuoteData.Success>(timed.quote.first())
            assertEquals(SwapProvider.NEAR, settled.quote.provider)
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
     * NEAR failing fast while SwapKit is slow, with no quote yet: SwapKit is never cut at 15 s but awaited until it
     * answers (or its own request times out), as iOS does, so its late quote still shows.
     */
    @Test
    fun aSlowSourceIsAwaitedWithoutAnySuccess() =
        runTest {
            val timed = timedAggregator()
            timed.requestExactInputQuote(
                amount = BigDecimal.ONE,
                address = "address",
                refundAddress = { "refund" },
                destinationAsset = CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
                slippage = BigDecimal("2")
            )
            near.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("near"))
            advanceTimeBy(60.seconds)
            runCurrent()

            assertEquals(0, maya.clearQuoteCallCount)
            assertEquals(SwapQuoteData.Loading, maya.quoteFlow.value)
            assertEquals(SwapQuoteData.Loading, timed.quote.first())

            maya.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "1", provider = SwapProvider.MAYA))
            assertEquals(SwapProvider.MAYA, assertIs<SwapQuoteData.Success>(timed.quote.first()).quote.provider)
            timed.cancelScope()
        }

    /**
     * Maya failing after the cutoff while NEAR is still loading never times NEAR out: NEAR's request keeps running
     * and its later quote shows, as it did without SwapKit.
     */
    @Test
    fun anotherSourcesErrorNeverCutsASlowNearShort() =
        runTest {
            val timed = timedAggregator()
            timed.requestExactInputQuote(
                amount = BigDecimal.ONE,
                address = "address",
                refundAddress = { "refund" },
                destinationAsset = CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
                slippage = BigDecimal("2")
            )
            advanceTimeBy(20.seconds)
            maya.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("maya"))
            advanceTimeBy(60.seconds)
            runCurrent()

            assertEquals(0, near.clearQuoteCallCount)
            assertEquals(SwapQuoteData.Loading, near.quoteFlow.value)
            assertEquals(SwapQuoteData.Loading, timed.quote.first())

            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "1", provider = SwapProvider.NEAR))
            assertEquals(SwapProvider.NEAR, assertIs<SwapQuoteData.Success>(timed.quote.first()).quote.provider)
            timed.cancelScope()
        }

    /** A source's own error is shown ahead of the timeout a slow source was settled with, whatever their order. */
    @Test
    fun aSourcesOwnErrorRanksAheadOfATimeout() {
        val nearError = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("near"))
        val timeout = SwapQuoteData.Error(SwapMode.EXACT_INPUT, SwapQuoteTimeoutException())

        assertEquals(nearError, selectSwapQuote(listOf(timeout, nearError), null))
        assertEquals(nearError, selectSwapQuote(listOf(nearError, timeout), null))
    }

    /**
     * Every round preselects its best quote again: a provider the user picked in one round is not carried into the
     * next, which shows the best "You get" first like the comparison does.
     */
    @Test
    fun aNewRoundPreselectsTheBestQuoteAgain() =
        runTest {
            val composite = CompositeSwapAsset(listOf(nearBtc, mayaBtc))
            aggregator.requestExactInputQuote(BigDecimal.ONE, "address", { "refund" }, composite, TWO)
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "10", provider = SwapProvider.NEAR))
            maya.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.MAYA))
            aggregator.selectProvider(SwapProvider.MAYA)
            assertEquals(SwapProvider.MAYA, assertIs<SwapQuoteData.Success>(aggregator.quote.first()).quote.provider)

            aggregator.requestExactInputQuote(BigDecimal.ONE, "address", { "refund" }, composite, TWO)
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "10", provider = SwapProvider.NEAR))
            maya.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.MAYA))

            assertEquals(SwapProvider.NEAR, assertIs<SwapQuoteData.Success>(aggregator.quote.first()).quote.provider)
        }

    /**
     * A round started while a request is still being dispatched, here by a source clearing the quote as it is asked,
     * is never timed out by the watcher of the request it interrupted: the watcher is bound to its own round.
     */
    @Test
    fun aSlowSourceWatcherIsBoundToTheRoundItWasStartedFor() =
        runTest {
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job())
            lateinit var timed: SwapAggregatorRepositoryImpl
            val interrupting = InterruptingSource(maya) { timed.clearQuote() }
            timed = SwapAggregatorRepositoryImpl(sources = listOf(near, interrupting), scope = scope)

            timed.requestExactInputQuote(
                BigDecimal.ONE,
                "address",
                { "refund" },
                CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
                TWO
            )
            assertEquals(1, maya.clearQuoteCallCount)
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "1", provider = SwapProvider.NEAR))
            maya.quoteFlow.value = SwapQuoteData.Loading
            advanceTimeBy(16.seconds)
            runCurrent()

            assertEquals(1, maya.clearQuoteCallCount)
            assertEquals(SwapQuoteData.Loading, maya.quoteFlow.value)
            scope.cancel()
        }

    /**
     * Once every provider settled without a quote the watcher ends instead of staying parked, so a quote that
     * shows up later for the round never times the other provider out.
     */
    @Test
    fun theWatcherEndsWhenEveryProviderSettledWithoutAQuote() =
        runTest {
            val timed = timedAggregator()
            val composite = CompositeSwapAsset(listOf(nearBtc, mayaBtc))
            timed.requestExactInputQuote(BigDecimal.ONE, "address", { "refund" }, composite, BigDecimal("2"))
            near.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("near"))
            maya.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("maya"))
            advanceTimeBy(16.seconds)
            runCurrent()

            maya.quoteFlow.value = SwapQuoteData.Loading
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "1", provider = SwapProvider.NEAR))
            advanceTimeBy(60.seconds)
            runCurrent()

            assertEquals(0, maya.clearQuoteCallCount)
            assertEquals(SwapQuoteData.Loading, maya.quoteFlow.value)
            timed.cancelScope()
        }

    /** A new round drops the previous round's timeouts. */
    @Test
    fun aNewRoundClearsTheTimeoutsOfThePreviousOne() =
        runTest {
            val timed = timedAggregator()
            val composite = CompositeSwapAsset(listOf(nearBtc, mayaBtc))
            timed.requestExactInputQuote(BigDecimal.ONE, "address", { "refund" }, composite, BigDecimal("2"))
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "1", provider = SwapProvider.NEAR))
            advanceTimeBy(16.seconds)
            runCurrent()

            timed.requestExactInputQuote(BigDecimal.ONE, "address", { "refund" }, composite, BigDecimal("2"))

            assertEquals(listOf(SwapQuoteData.Loading, SwapQuoteData.Loading), timed.quotes.first())
            timed.cancelScope()
        }

    /**
     * A source that routes several providers settles to several results at once: the aggregate lists them all
     * next to NEAR's, and selects the best "You get" across every source.
     */
    @Test
    fun theQuotesOfEverySourceAreConcatenatedAndTheBestIsSelectedAcrossThem() =
        runTest {
            val nearQuote = SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.NEAR))
            val mayaQuote = SwapQuoteData.Success(quote(amountOutFormatted = "7", provider = SwapProvider.MAYA))
            val mayaError = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("other route"))
            near.quotesFlow.value = listOf(nearQuote)
            maya.quotesFlow.value = listOf(mayaQuote, mayaError)

            assertEquals(listOf(nearQuote, mayaQuote, mayaError), aggregator.quotes.first())
            assertEquals(mayaQuote, aggregator.quote.first())

            aggregator.selectProvider(SwapProvider.NEAR)

            assertEquals(nearQuote, aggregator.quote.first())
        }

    /** A source that is still loading any of its results holds the round back like a single provider does. */
    @Test
    fun aSourceLoadingNextToItsSettledResultsKeepsTheRoundLoading() =
        runTest {
            near.quotesFlow.value =
                listOf(SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.NEAR)))
            maya.quotesFlow.value = listOf(SwapQuoteData.Loading)

            assertEquals(SwapQuoteData.Loading, aggregator.quote.first())
        }

    /** A source that routes several providers is handed the composite of its own providers' sub-assets only. */
    @Test
    fun aMultiProviderSourceGetsTheCompositeOfItsOwnSubAssets() {
        val swapkit = FakeSwapRepository(listOf(SwapProvider.MAYA, SwapProvider.NEAR))
        val routed = SwapAggregatorRepositoryImpl(sources = listOf(swapkit), scope = testScope)

        routed.requestExactInputQuote(
            amount = BigDecimal.ONE,
            address = "address",
            refundAddress = { "refund" },
            destinationAsset = CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
            slippage = BigDecimal("2")
        )
        routed.requestExactInputQuote(
            amount = BigDecimal.ONE,
            address = "address",
            refundAddress = { "refund" },
            destinationAsset = CompositeSwapAsset(listOf(mayaBtc)),
            slippage = BigDecimal("2")
        )

        assertEquals(listOf(CompositeSwapAsset(listOf(mayaBtc, nearBtc)), mayaBtc), swapkit.requestedAssets)
    }

    /** NEAR's source gets NEAR's sub-asset alone, never the composite. */
    @Test
    fun aSingleProviderSourceGetsItsSubAsset() {
        aggregator.requestExactInputQuote(
            amount = BigDecimal.ONE,
            address = "address",
            refundAddress = { "refund" },
            destinationAsset = CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
            slippage = BigDecimal("2")
        )

        assertEquals(listOf<SwapAsset>(nearBtc), near.requestedAssets)
        assertEquals(listOf<SwapAsset>(mayaBtc), maya.requestedAssets)
    }

    /** The deposit of a swap is submitted to the source that owns the quote's provider, and to no other. */
    @Test
    fun aDepositIsSubmittedToTheSourceOwningItsProvider() =
        runTest {
            val mayaQuote = quote(amountOutFormatted = "1", provider = SwapProvider.MAYA)
            val proposal = mockk<SwapTransactionProposal> { every { quote } returns mayaQuote }

            aggregator.submitDepositTransaction("txid", proposal)

            assertEquals(listOf("txid"), maya.submittedTxIds)
            assertEquals(emptyList<String>(), near.submittedTxIds)
        }

    /** The status of a swap is checked by the source that owns the provider its metadata names. */
    @Test
    fun aStatusIsCheckedByTheSourceOwningItsProvider() =
        runTest {
            val mayaSwap = mockk<TransactionSwapMetadata> { every { provider } returns "maya" }
            val nearSwap = mockk<TransactionSwapMetadata> { every { provider } returns "near" }

            assertEquals(maya.status, aggregator.checkSwapStatus(mayaSwap))
            assertEquals(near.status, aggregator.checkSwapStatus(nearSwap))
            assertEquals(listOf(mayaSwap), maya.checkedSwaps)
            assertEquals(listOf(nearSwap), near.checkedSwaps)
        }

    /** A provider no source quotes cannot be submitted or tracked. */
    @Test
    fun aProviderWithoutASourceIsRejected() =
        runTest {
            val nearOnly = SwapAggregatorRepositoryImpl(sources = listOf(near), scope = testScope)
            val mayaSwap = mockk<TransactionSwapMetadata> { every { provider } returns "maya" }

            assertFailsWith<IllegalArgumentException> { nearOnly.checkSwapStatus(mayaSwap) }
        }

    /**
     * A slow source that settled after the watcher's snapshot but before its timeout applied keeps its result: the
     * source is re-read before it is timed out.
     */
    @Test
    fun aSourceSettlingBeforeTheTimeoutAppliesIsNotTimedOut() =
        runTest {
            val settling = SettlingSource(maya)
            val timed =
                SwapAggregatorRepositoryImpl(
                    sources = listOf(near, settling),
                    scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job())
                )
            timed.requestExactInputQuote(
                BigDecimal.ONE,
                "address",
                { "refund" },
                CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
                TWO
            )
            val mayaQuote = SwapQuoteData.Success(quote(amountOutFormatted = "2", provider = SwapProvider.MAYA))
            settling.settleOnReRead = mayaQuote
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "1", provider = SwapProvider.NEAR))
            advanceTimeBy(16.seconds)
            runCurrent()

            assertEquals(0, maya.clearQuoteCallCount)
            assertEquals(mayaQuote, timed.quote.first())
            timed.cancelScope()
        }

    /**
     * NEAR next to a SwapKit source quoting Maya and Flashnet: all three results are listed, the best "You get" is
     * selected across them, and any of them can be chosen.
     */
    @Test
    fun theBestOfThreeProvidersIsSelected() =
        runTest {
            val swapkit = FakeSwapRepository(listOf(SwapProvider.MAYA, SwapProvider.FLASHNET))
            val three = SwapAggregatorRepositoryImpl(sources = listOf(near, swapkit), scope = testScope)
            val nearQuote = SwapQuoteData.Success(quote(amountOutFormatted = "5", provider = SwapProvider.NEAR))
            val mayaQuote = SwapQuoteData.Success(quote(amountOutFormatted = "6", provider = SwapProvider.MAYA))
            val flashnetQuote = SwapQuoteData.Success(quote(amountOutFormatted = "7", provider = SwapProvider.FLASHNET))
            near.quotesFlow.value = listOf(nearQuote)
            swapkit.quotesFlow.value = listOf(mayaQuote, flashnetQuote)

            assertEquals(listOf(nearQuote, mayaQuote, flashnetQuote), three.quotes.first())
            assertEquals(flashnetQuote, three.quote.first())

            three.selectProvider(SwapProvider.MAYA)

            assertEquals(mayaQuote, three.quote.first())
        }

    /**
     * A SwapKit source still loading Maya's and Flashnet's quotes 15 s in, once NEAR offered one, is settled as a
     * single timeout so NEAR's quote shows.
     */
    @Test
    fun aSlowSwapkitSourceOfTwoProvidersTimesOutOnce() =
        runTest {
            val swapkit = FakeSwapRepository(listOf(SwapProvider.MAYA, SwapProvider.FLASHNET))
            val timed =
                SwapAggregatorRepositoryImpl(
                    sources = listOf(near, swapkit),
                    scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job())
                )
            timed.requestExactInputQuote(
                BigDecimal.ONE,
                "address",
                { "refund" },
                CompositeSwapAsset(listOf(nearBtc, mayaBtc, flashnetBtc)),
                TWO
            )
            near.quoteFlow.value = SwapQuoteData.Success(quote(amountOutFormatted = "1", provider = SwapProvider.NEAR))
            advanceTimeBy(16.seconds)
            runCurrent()

            assertEquals(SwapProvider.NEAR, assertIs<SwapQuoteData.Success>(timed.quote.first()).quote.provider)
            val timedOut =
                timed.quotes
                    .first()
                    .orEmpty()
                    .filterIsInstance<SwapQuoteData.Error>()
                    .single()
            assertIs<SwapQuoteTimeoutException>(timedOut.exception)
            assertEquals(1, swapkit.clearQuoteCallCount)
            assertEquals(listOf<SwapAsset>(CompositeSwapAsset(listOf(mayaBtc, flashnetBtc))), swapkit.requestedAssets)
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

    private val flashnetBtc = mayaBtc.copy(provider = SwapProvider.FLASHNET)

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

/**
 * A minimal, hand-written [SwapRepository] double of one quote source quoting [providers]: [quotesFlow] lets a test
 * drive that source's results directly, and [quoteFlow] its single result, without going through the real
 * (network-backed) request/settle machinery that [SwapRepositoryImplTest] already covers.
 */
internal class FakeSwapRepository(
    override val providers: List<SwapProvider>
) : SwapRepository {
    override val assets = MutableStateFlow(SwapAssetsData())

    val quotesFlow = MutableStateFlow<List<SwapQuoteData>?>(null)

    /** The source's result as a single entry of [quotesFlow]. */
    val quoteFlow = SingleQuote(quotesFlow)

    private val selectedProvider = MutableStateFlow<SwapProvider?>(null)

    override val quotes = quotesFlow

    override val quote = combine(quotesFlow, selectedProvider) { all, selected -> selectSwapQuote(all, selected) }

    val status = mockk<SwapQuoteStatus>()

    var clearQuoteCallCount = 0
        private set

    var lastZecAddress: SwapZecAddressSource? = null
        private set

    val requestedAssets = mutableListOf<SwapAsset>()

    val submittedTxIds = mutableListOf<String>()

    val checkedSwaps = mutableListOf<TransactionSwapMetadata>()

    override fun selectProvider(provider: SwapProvider) = selectedProvider.update { provider }

    override fun requestRefreshAssets() = Unit

    override suspend fun requestRefreshAssetsOnce() = Unit

    override fun requestExactInputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        lastZecAddress = refundAddress
        requestedAssets += destinationAsset
        quoteFlow.value = SwapQuoteData.Loading
    }

    override fun requestExactOutputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        lastZecAddress = refundAddress
        requestedAssets += destinationAsset
        quoteFlow.value = SwapQuoteData.Loading
    }

    override fun requestFlexInputIntoZec(
        amount: BigDecimal,
        refundAddress: String,
        destinationAddress: SwapZecAddressSource,
        originAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        lastZecAddress = destinationAddress
        requestedAssets += originAsset
        quoteFlow.value = SwapQuoteData.Loading
    }

    override suspend fun submitDepositTransaction(txId: String, transactionProposal: SwapTransactionProposal) {
        submittedTxIds += txId
    }

    override suspend fun checkSwapStatus(swapMetadata: TransactionSwapMetadata): SwapQuoteStatus {
        checkedSwaps += swapMetadata
        return status
    }

    override fun clear() = clearQuote()

    override fun clearQuote() {
        clearQuoteCallCount++
        quoteFlow.value = null
    }
}

/**
 * [delegate] whose [quote], collected a second time, first settles to [settleOnReRead]: a source settling between the
 * slow-source watcher's snapshot and its re-read.
 */
private class SettlingSource(
    private val delegate: FakeSwapRepository
) : SwapRepository by delegate {
    var settleOnReRead: SwapQuoteData? = null

    private var collections = 0

    override val quote: Flow<SwapQuoteData?> =
        flow {
            if (collections++ > 0) {
                settleOnReRead?.let { settled -> delegate.quoteFlow.value = settled }
                settleOnReRead = null
            }
            emitAll(delegate.quote)
        }
}

/** [delegate] that runs [onRequest] once it was asked for an exact-input quote: a round started mid-dispatch. */
private class InterruptingSource(
    private val delegate: FakeSwapRepository,
    private val onRequest: () -> Unit,
) : SwapRepository by delegate {
    override fun requestExactInputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        delegate.requestExactInputQuote(amount, address, refundAddress, destinationAsset, slippage)
        onRequest()
    }
}

/** A view of [quotes] as one result: reading it gives the only entry, setting it replaces the list with it. */
internal class SingleQuote(
    private val quotes: MutableStateFlow<List<SwapQuoteData>?>
) {
    var value: SwapQuoteData?
        get() = quotes.value?.singleOrNull()
        set(value) {
            quotes.value = value?.let(::listOf)
        }
}
