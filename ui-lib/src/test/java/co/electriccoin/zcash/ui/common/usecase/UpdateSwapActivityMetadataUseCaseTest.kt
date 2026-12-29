package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.FakeSwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * An expired swap is terminal, but a Maya swap only expires because its deposit was not seen in time and may still
 * be completed or refunded. Displaying an expired Maya swap asks about it once per app session however long ago it
 * expired, as iOS does; an expired NEAR swap is never asked again. A swap of a provider no active source serves is
 * never checked.
 */
class UpdateSwapActivityMetadataUseCaseTest {
    private val account =
        mockk<WalletAccount> { every { sdkAccount } returns Account.new(AccountUuid.new(ByteArray(16))) }
    private val otherAccount =
        mockk<WalletAccount> { every { sdkAccount } returns Account.new(AccountUuid.new(ByteArray(16) { 1 })) }
    private val getSwapStatus =
        mockk<GetSwapStatusUseCase> {
            coEvery { this@mockk.invoke(any()) } returns
                SwapQuoteStatusData(status = FakeSwapQuoteStatus(status = SwapStatus.SUCCESS), isLoading = false)
            coEvery { recheckExpired(any()) } returns Unit
            every { isTracked(any()) } answers { firstArg<TransactionSwapMetadata>().provider != "flashnet" }
        }

    /** Each expired Maya swap, recent or days old, is asked once however often it is displayed in a session. */
    @Test
    fun anExpiredMayaSwapIsCheckedOncePerSession() =
        runBlocking<Unit> {
            val recent = expired(provider = "maya", depositTxId = "mayatx", expiredAgo = Duration.ofHours(1))
            val old = expired(provider = "maya", depositTxId = "oldtx", expiredAgo = Duration.ofDays(2))
            val useCase = useCase(recent, old)

            repeat(2) {
                useCase(ActivityData.BySwap(recent))
                useCase(ActivityData.BySwap(old))
            }

            coVerify(timeout = TIMEOUT_MS, exactly = 1) { getSwapStatus.recheckExpired(recent) }
            coVerify(timeout = TIMEOUT_MS, exactly = 1) { getSwapStatus.recheckExpired(old) }
            delay(SETTLE_MS)
            coVerify(exactly = 2) { getSwapStatus.recheckExpired(any()) }
            coVerify(exactly = 0) { getSwapStatus(any()) }
        }

    /**
     * Many expired swaps displayed at once are asked one after another with a pause between them, so their `/track`
     * calls do not burst into the gateway's rate limit.
     */
    @Test
    fun consecutiveRechecksAreSpaced() =
        runBlocking<Unit> {
            val asked = Collections.synchronizedList(mutableListOf<Long>())
            coEvery { getSwapStatus.recheckExpired(any()) } coAnswers {
                asked += System.nanoTime()
            }
            val first = expired(provider = "maya", depositTxId = "tx1", expiredAgo = Duration.ofDays(3))
            val second = expired(provider = "maya", depositTxId = "tx2", expiredAgo = Duration.ofDays(3))
            val useCase = useCase(first, second)

            useCase(ActivityData.BySwap(first))
            useCase(ActivityData.BySwap(second))

            coVerify(timeout = TIMEOUT_MS, exactly = 2) { getSwapStatus.recheckExpired(any()) }
            withTimeout(TIMEOUT_MS) { while (asked.size < 2) delay(POLL_MS) }
            val gapMs = (asked[1] - asked[0]) / NANOS_PER_MS
            assertTrue(gapMs >= MIN_RECHECK_GAP_MS, "re-checks only $gapMs ms apart")
        }

    /** The once-per-session set lives in memory: a new app session asks about the expired swap again. */
    @Test
    fun aNewAppSessionAsksAgain() =
        runBlocking<Unit> {
            val maya = expired(provider = "maya", depositTxId = "mayatx", expiredAgo = Duration.ofHours(1))

            useCase(maya)(ActivityData.BySwap(maya))
            coVerify(timeout = TIMEOUT_MS, exactly = 1) { getSwapStatus.recheckExpired(maya) }
            useCase(maya)(ActivityData.BySwap(maya))

            coVerify(timeout = TIMEOUT_MS, exactly = 2) { getSwapStatus.recheckExpired(maya) }
        }

    /**
     * The session's check of an expired swap is used up only once it ran: a check the account switch cancelled is
     * asked again once the account is back and the swap is displayed again, and then never again.
     */
    @Test
    fun anExpiredCheckCancelledByAnAccountSwitchIsAskedAgain() =
        runBlocking<Unit> {
            val maya = expired(provider = "maya", depositTxId = "mayatx", expiredAgo = Duration.ofHours(1))
            val firstCheckCancelled = CompletableDeferred<Unit>()
            var checks = 0
            coEvery { getSwapStatus.recheckExpired(maya) } coAnswers {
                if (++checks == 1) {
                    try {
                        awaitCancellation()
                    } finally {
                        firstCheckCancelled.complete(Unit)
                    }
                }
            }
            val selectedAccount = MutableStateFlow<WalletAccount?>(account)
            val useCase = useCase(maya, selectedAccount = selectedAccount)

            useCase(ActivityData.BySwap(maya))
            coVerify(timeout = TIMEOUT_MS, exactly = 1) { getSwapStatus.recheckExpired(maya) }
            selectedAccount.value = otherAccount
            withTimeout(TIMEOUT_MS) { firstCheckCancelled.await() }
            selectedAccount.value = account
            useCase(ActivityData.BySwap(maya))

            coVerify(timeout = TIMEOUT_MS, exactly = 2) { getSwapStatus.recheckExpired(maya) }
            useCase(ActivityData.BySwap(maya))
            delay(SETTLE_MS)
            coVerify(exactly = 2) { getSwapStatus.recheckExpired(maya) }
        }

    @Test
    fun anExpiredNearSwapIsNotCheckedAgain() =
        runBlocking<Unit> {
            val near = expired(provider = "near", depositTxId = null, expiredAgo = Duration.ofHours(1))
            val useCase = useCase(near)

            useCase(ActivityData.BySwap(near))

            delay(SETTLE_MS)
            coVerify(exactly = 0) { getSwapStatus(any()) }
            coVerify(exactly = 0) { getSwapStatus.recheckExpired(any()) }
        }

    /**
     * A record of a provider no active source serves, pending or recently expired, is never queued: it keeps its
     * saved status instead of being polled for the app's life.
     */
    @Test
    fun aSwapOfAProviderNoSourceServesIsNeverChecked() =
        runBlocking<Unit> {
            val expired = expired(provider = "flashnet", depositTxId = "flashtx", expiredAgo = Duration.ofHours(1))
            val pending = expired.copy(depositTxId = "flashpendingtx", status = SwapStatus.PENDING)
            val useCase = useCase(expired, pending)

            useCase(ActivityData.BySwap(expired))
            useCase(ActivityData.BySwap(pending))

            delay(SETTLE_MS)
            coVerify(exactly = 0) { getSwapStatus(any()) }
            coVerify(exactly = 0) { getSwapStatus.recheckExpired(any()) }
        }

    private fun useCase(
        vararg swaps: TransactionSwapMetadata,
        selectedAccount: Flow<WalletAccount?> = flowOf(account),
    ): UpdateSwapActivityMetadataUseCase {
        val metadataRepository =
            mockk<MetadataRepository>(relaxed = true) {
                swaps.forEach { swap -> coEvery { getSwapMetadata(swap.swapKey) } returns swap }
            }
        return UpdateSwapActivityMetadataUseCase(
            accountDataSource =
                mockk<AccountDataSource> { every { this@mockk.selectedAccount } returns selectedAccount },
            metadataRepository = metadataRepository,
            getSwapStatus = getSwapStatus
        )
    }

    private fun expired(provider: String, depositTxId: String?, expiredAgo: Duration) =
        TransactionSwapMetadata(
            depositAddress = if (provider == "maya") "u1mayavault" else "t1near",
            provider = provider,
            totalFees = Zatoshi(0),
            totalFeesUsd = BigDecimal.ZERO,
            lastUpdated = Instant.now() - expiredAgo,
            origin = SwapAssetTestFixture.zecSimpleAsset(),
            destination = SwapAssetTestFixture.simpleAsset(),
            mode = SwapMode.EXACT_INPUT,
            status = SwapStatus.EXPIRED,
            amountOutFormatted = BigDecimal.ONE,
            depositTxId = depositTxId,
            deadline = Instant.now() - expiredAgo,
        )
}

private const val TIMEOUT_MS = 5_000L
private const val POLL_MS = 10L

private const val SETTLE_MS = 300L

private const val NANOS_PER_MS = 1_000_000L

private const val MIN_RECHECK_GAP_MS = 500L
