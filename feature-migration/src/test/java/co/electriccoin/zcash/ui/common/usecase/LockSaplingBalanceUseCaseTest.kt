package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.OrchardMigrationSdk
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class LockSaplingBalanceUseCaseTest {
    private val account =
        mockk<ZodlAccount> {
            every { saplingBalance } returns
                WalletBalance(
                    available = Zatoshi(500_000L),
                    changePending = Zatoshi(0L),
                    valuePending = Zatoshi(1_000L)
                )
        }
    private val guard =
        mockk<SaplingMigrationGuard> {
            coEvery { requireLeftover(KEY) } returns account
            every { stepAside(any(), any()) } just runs
        }
    private val sdk = mockk<OrchardMigrationSdk> { coEvery { lockRemainingBalance(any()) } just runs }
    private val snapshots =
        mockk<WalletSnapshotDataSource> {
            val snapshot = mockk<WalletSnapshot> { every { status } returns Synchronizer.Status.SYNCED }
            every { observe() } returns MutableStateFlow(snapshot)
        }
    private val lock =
        LockSaplingBalanceUseCase(
            saplingMigrationGuard = guard,
            walletSnapshotDataSource = snapshots,
            getOrchardMigrationSdk = mockk { coEvery { this@mockk(KEY) } returns sdk }
        )

    @Test
    fun locksOnlySaplingOfThatAccountThenHidesTheBannerAtTheAvailableBalance() =
        runTest {
            assertEquals(SaplingEligibility.Eligible(account), lock(KEY))

            coVerifyOrder {
                guard.requireLeftover(KEY)
                sdk.lockRemainingBalance(TransactionPool.SAPLING)
                guard.stepAside(KEY, 500_000L)
            }
            confirmVerified(sdk)
        }

    @Test
    fun aBalanceThatIsNoLongerALeftoverIsNotLocked() =
        runTest {
            coEvery { guard.requireLeftover(KEY) } throws
                SaplingMigrationIneligibleException(SaplingMigrationIneligibility.ABOVE_LEFTOVER_LIMIT)

            assertEquals(SaplingEligibility.Rejected, lock(KEY))

            coVerify(exactly = 0) { sdk.lockRemainingBalance(any()) }
            verify(exactly = 0) { guard.stepAside(any(), any()) }
        }

    @Test
    fun aFailedLockKeepsTheBanner() =
        runTest {
            coEvery { sdk.lockRemainingBalance(any()) } throws IllegalStateException("lock")

            assertFailsWith<IllegalStateException> { lock(KEY) }

            verify(exactly = 0) { guard.stepAside(any(), any()) }
        }

    @Test
    fun leavingTheScreenDoesNotInterruptALockThatStarted() =
        runTest {
            val engine = CompletableDeferred<Unit>()
            coEvery { sdk.lockRemainingBalance(any()) } coAnswers { engine.await() }
            val job = launch { lock(KEY) }
            runCurrent()

            job.cancel()
            engine.complete(Unit)
            runCurrent()

            verify(exactly = 1) { guard.stepAside(KEY, 500_000L) }
        }
}

private const val KEY = "account-key"
