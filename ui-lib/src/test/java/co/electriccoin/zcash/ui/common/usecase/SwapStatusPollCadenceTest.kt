package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.FakeSwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.toJavaInstant

/**
 * A SwapKit-routed swap's status is asked often right after its deposit and less and less after that, and a failed
 * `/track` is retried with a backoff; a NEAR swap keeps its fixed cadence and stops at the first failure. Every
 * test runs on virtual time, the clock following the test scheduler.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapStatusPollCadenceTest {
    private val account =
        mockk<WalletAccount> { every { sdkAccount } returns Account.new(AccountUuid.new(ByteArray(16))) }

    @Test
    fun theBackedOffIntervalGrowsWithTheTimeSinceTheDeposit() {
        assertEquals(15.seconds, backedOffStatusPollInterval(0.seconds))
        assertEquals(15.seconds, backedOffStatusPollInterval(5.minutes - 1.seconds))
        assertEquals(60.seconds, backedOffStatusPollInterval(5.minutes))
        assertEquals(60.seconds, backedOffStatusPollInterval(30.minutes - 1.seconds))
        assertEquals(5.minutes, backedOffStatusPollInterval(30.minutes))
        assertEquals(5.minutes, backedOffStatusPollInterval(3.minutes * 100))
    }

    @Test
    fun theErrorRetryDelayDoublesUpToFiveMinutes() {
        assertEquals(30.seconds, statusErrorRetryDelay(30.seconds, 1))
        assertEquals(60.seconds, statusErrorRetryDelay(30.seconds, 2))
        assertEquals(120.seconds, statusErrorRetryDelay(30.seconds, 3))
        assertEquals(240.seconds, statusErrorRetryDelay(30.seconds, 4))
        assertEquals(5.minutes, statusErrorRetryDelay(30.seconds, 5))
        assertEquals(5.minutes, statusErrorRetryDelay(30.seconds, 1_000))
    }

    /** The detail screen asks a NEAR swap every 30 s, exactly as before. */
    @Test
    fun theDetailPollsANearSwapEveryThirtySeconds() =
        runTest {
            val swap = swap(provider = "near")
            val calls = statusCalls(swap) { pending() }

            observe(swap)
            runCurrent()
            assertEquals(1, calls.size)

            advanceTimeBy(10.minutes)
            runCurrent()

            assertEquals(21, calls.size)
            assertTrue(calls.zipWithNext { a, b -> b - a }.all { it == 30.seconds })
        }

    /** The detail screen stops polling a NEAR swap at its first failed lookup, exactly as before. */
    @Test
    fun theDetailStopsPollingANearSwapAtTheFirstError() =
        runTest {
            val swap = swap(provider = "near")
            val calls = statusCalls(swap) { error("offline") }
            val emitted = observe(swap)

            advanceTimeBy(10.minutes)
            runCurrent()

            assertEquals(1, calls.size)
            assertTrue(emitted.last().error is IllegalStateException)
        }

    /**
     * The detail screen asks a Maya swap every 30 s for the first five minutes after the deposit, then every
     * minute, then every five minutes after half an hour.
     */
    @Test
    fun theDetailBacksOffPollingAMayaSwap() =
        runTest {
            val swap = swap(provider = "maya")
            val calls = statusCalls(swap) { pending() }

            observe(swap)
            advanceTimeBy(60.minutes)
            runCurrent()

            val gaps = calls.zipWithNext { a, b -> (a - start) to (b - a) }
            assertTrue(gaps.filter { (at, _) -> at < 5.minutes }.all { (_, gap) -> gap == 30.seconds })
            assertTrue(
                gaps.filter { (at, _) -> at >= 5.minutes && at < 30.minutes }.all { (_, gap) -> gap == 60.seconds }
            )
            assertTrue(gaps.filter { (at, _) -> at >= 30.minutes }.all { (_, gap) -> gap == 5.minutes })
            assertEquals(10 + 25 + 7, calls.size)
        }

    /**
     * A failed `/track` of a Maya swap shows its error and is retried with a growing delay instead of ending the
     * polling; the next success clears the error.
     */
    @Test
    fun theDetailRetriesAFailedMayaLookupWithABackoff() =
        runTest {
            val swap = swap(provider = "maya")
            var failures = 3
            val calls =
                statusCalls(swap) {
                    check(failures-- <= 0) { "offline" }
                    pending()
                }
            val emitted = observe(swap)

            runCurrent()
            assertTrue(emitted.last().error is IllegalStateException)

            advanceTimeBy(4.minutes)
            runCurrent()

            val gaps = calls.zipWithNext { a, b -> b - a }
            assertEquals(listOf(30.seconds, 60.seconds, 120.seconds), gaps.take(3))
            assertNull(emitted.last().error)
            assertEquals(SwapStatus.PENDING, emitted.last().status?.status)
        }

    /** The activity list checks a NEAR swap every 15 s, exactly as before. */
    @Test
    fun theActivityListChecksANearSwapEveryFifteenSeconds() =
        runTest {
            val near = swap(provider = "near")
            val calls = activityCalls(near)

            advanceTimeBy(10.minutes - 1.milliseconds)
            runCurrent()

            assertEquals(40, calls.getValue(near.swapKey).size)
        }

    /**
     * The activity list checks a Maya swap at most every 15 s for five minutes after the deposit, then every minute,
     * then every five minutes; its longer pauses never hold up a NEAR swap's checks, while a NEAR swap's wait in the
     * pipeline may push a Maya check back by up to its own 15 s.
     */
    @Test
    fun theActivityListBacksOffAMayaSwapWithoutHoldingUpNear() =
        runTest {
            val maya = swap(provider = "maya")
            val near = swap(provider = "near")
            val calls = activityCalls(maya, near)

            advanceTimeBy(60.minutes)
            runCurrent()

            val mayaGaps = calls.getValue(maya.swapKey).zipWithNext { a, b -> (a - start) to (b - a) }
            assertTrue(
                mayaGaps.all { (at, gap) -> gap >= backedOffStatusPollInterval(at) - 1.seconds },
                "Maya gaps: $mayaGaps"
            )
            assertTrue(mayaGaps.filter { (at, _) -> at >= 30.minutes }.all { (_, gap) -> gap < 6.minutes })
            assertTrue(calls.getValue(maya.swapKey).count { it - start < 5.minutes } >= 9)
            val nearGaps = calls.getValue(near.swapKey).zipWithNext { a, b -> b - a }
            assertTrue(nearGaps.all { it < 20.seconds }, "NEAR gaps: $nearGaps")
        }

    private val start = Instant.fromEpochSeconds(1_700_000_000)

    private fun TestScope.clock() =
        object : Clock {
            override fun now() = start + testScheduler.currentTime.milliseconds
        }

    private fun pending(): SwapQuoteStatus = FakeSwapQuoteStatus(status = SwapStatus.PENDING)

    /** The times of every status lookup of [swap], each answered by [answer]. */
    private fun TestScope.statusCalls(
        swap: TransactionSwapMetadata,
        answer: () -> SwapQuoteStatus
    ): MutableList<Instant> {
        val calls = mutableListOf<Instant>()
        val clock = clock()
        coEvery { swapRepository.checkSwapStatus(swap) } answers {
            calls += clock.now()
            answer()
        }
        coEvery { metadataRepository.getSwapMetadata(swap.swapKey) } returns swap
        return calls
    }

    private fun TestScope.observe(swap: TransactionSwapMetadata): List<SwapQuoteStatusData> {
        val emitted = mutableListOf<SwapQuoteStatusData>()
        backgroundScope.launch {
            GetSwapStatusUseCase(metadataRepository, swapRepository, clock()).observe(swap.swapKey).collect {
                emitted += it
            }
        }
        return emitted
    }

    /**
     * Shows every swap of [swaps] in the activity list once and returns the times each was checked, keyed by
     * [TransactionSwapMetadata.swapKey]; every check answers pending.
     */
    private fun TestScope.activityCalls(vararg swaps: TransactionSwapMetadata): Map<String, MutableList<Instant>> {
        val calls = swaps.associate { it.swapKey to mutableListOf<Instant>() }
        val clock = clock()
        val getSwapStatus =
            mockk<GetSwapStatusUseCase> {
                coEvery { this@mockk.invoke(any()) } answers {
                    calls.getValue(firstArg()) += clock.now()
                    SwapQuoteStatusData(status = pending(), isLoading = false)
                }
                every { isTracked(any()) } returns true
            }
        swaps.forEach { swap -> coEvery { metadataRepository.getSwapMetadata(swap.swapKey) } returns swap }
        val useCase =
            UpdateSwapActivityMetadataUseCase(
                accountDataSource = mockk<AccountDataSource> { every { selectedAccount } returns flowOf(account) },
                metadataRepository = metadataRepository,
                getSwapStatus = getSwapStatus,
                clock = clock,
                scope = backgroundScope,
            )
        runCurrent()
        swaps.forEach { useCase(ActivityData.BySwap(it)) }
        runCurrent()
        return calls
    }

    private val metadataRepository = mockk<MetadataRepository>(relaxed = true)

    private val swapRepository = mockk<SwapRepository> { every { providers } returns SwapProvider.entries }

    private fun swap(provider: String): TransactionSwapMetadata =
        TransactionSwapMetadata(
            depositAddress = if (provider == "maya") "u1mayavault" else "t1near",
            provider = provider,
            totalFees = Zatoshi(0),
            totalFeesUsd = BigDecimal.ZERO,
            lastUpdated = start.toJavaInstant(),
            origin = SwapAssetTestFixture.zecSimpleAsset(),
            destination = SwapAssetTestFixture.simpleAsset(),
            mode = SwapMode.EXACT_INPUT,
            status = SwapStatus.PENDING,
            amountOutFormatted = BigDecimal.ONE,
            depositTxId = if (provider == "maya") "mayatx" else null,
            deadline = (start + 75.minutes).toJavaInstant(),
        )
}
