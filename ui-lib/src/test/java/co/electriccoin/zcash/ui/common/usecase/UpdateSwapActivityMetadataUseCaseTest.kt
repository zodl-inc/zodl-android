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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import kotlin.test.Test

/**
 * An expired swap is terminal, but a Maya swap only expires because its deposit was not seen in time and may still
 * execute. Displaying a recently expired Maya swap checks its status once per app session; an expired NEAR swap and
 * an old expired Maya swap are never checked again. A swap of a provider no active source serves is never checked.
 */
class UpdateSwapActivityMetadataUseCaseTest {
    private val account =
        mockk<WalletAccount> { every { sdkAccount } returns Account.new(AccountUuid.new(ByteArray(16))) }
    private val getSwapStatus =
        mockk<GetSwapStatusUseCase> {
            coEvery { this@mockk.invoke(any()) } returns
                SwapQuoteStatusData(status = FakeSwapQuoteStatus(status = SwapStatus.SUCCESS), isLoading = false)
            every { isTracked(any()) } answers { firstArg<TransactionSwapMetadata>().provider != "flashnet" }
        }

    @Test
    fun aRecentlyExpiredMayaSwapIsCheckedOncePerSession() =
        runBlocking<Unit> {
            val maya = expired(provider = "maya", depositTxId = "mayatx", expiredAgo = Duration.ofHours(1))
            val useCase = useCase(maya)

            useCase(ActivityData.BySwap(maya))
            useCase(ActivityData.BySwap(maya))

            coVerify(timeout = TIMEOUT_MS, exactly = 1) { getSwapStatus("mayatx") }
            delay(SETTLE_MS)
            coVerify(exactly = 1) { getSwapStatus(any()) }
        }

    @Test
    fun anExpiredNearSwapOrAnOldExpiredMayaSwapIsNotCheckedAgain() =
        runBlocking<Unit> {
            val near = expired(provider = "near", depositTxId = null, expiredAgo = Duration.ofHours(1))
            val oldMaya = expired(provider = "maya", depositTxId = "oldtx", expiredAgo = Duration.ofDays(2))
            val useCase = useCase(near, oldMaya)

            useCase(ActivityData.BySwap(near))
            useCase(ActivityData.BySwap(oldMaya))

            delay(SETTLE_MS)
            coVerify(exactly = 0) { getSwapStatus(any()) }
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
        }

    private fun useCase(vararg swaps: TransactionSwapMetadata): UpdateSwapActivityMetadataUseCase {
        val metadataRepository =
            mockk<MetadataRepository>(relaxed = true) {
                swaps.forEach { swap -> coEvery { getSwapMetadata(swap.swapKey) } returns swap }
            }
        return UpdateSwapActivityMetadataUseCase(
            accountDataSource = mockk<AccountDataSource> { every { selectedAccount } returns flowOf(account) },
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

    private companion object {
        const val TIMEOUT_MS = 5_000L
        const val SETTLE_MS = 300L
    }
}
