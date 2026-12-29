package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.model.zodlAccount
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class GetIsShieldReadyUseCaseTest {
    private val account = MutableStateFlow<WalletAccount?>(null)
    private val snapshot = MutableStateFlow<WalletSnapshot?>(null)
    private val snapshots = mockk<WalletSnapshotDataSource> { every { observe() } returns snapshot }
    private val useCase =
        GetIsShieldReadyUseCase(
            accountDataSource = mockk<AccountDataSource> { every { selectedAccount } returns account },
            walletSnapshotDataSource = snapshots,
            getIsWalletSyncing = GetIsWalletSyncingUseCase(snapshots),
        )

    /** Such as after a failed start, or with a synchronizer that never reports the locked amount. */
    @Test
    fun anUnknownLockedAmountHoldsShieldBackOnlyWhileInitializing() =
        assertReady(
            locked = null,
            expected = Synchronizer.Status.entries.associateWith { it !in NEVER_READY && it != INITIALIZING }
        )

    /** The status stays INITIALIZING while a migration holds the sync back, but the engine reports the amount. */
    @Test
    fun aKnownLockedAmountLeavesOnlyTheSyncToWaitFor() =
        assertReady(
            locked = 0L,
            expected = Synchronizer.Status.entries.associateWith { it !in NEVER_READY }
        )

    @Test
    fun shieldIsReadyWithoutASynchronizer() = runTest { assertEquals(true, useCase.observe().first()) }

    private fun assertReady(
        locked: Long?,
        expected: Map<Synchronizer.Status, Boolean>
    ) = runTest {
        account.value = zodlAccount(transparent = TRANSPARENT, transparentLocked = locked)
        val actual =
            Synchronizer.Status.entries.associateWith { status ->
                snapshot.value = mockk { every { this@mockk.status } returns status }
                useCase.observe().first()
            }
        assertEquals(expected, actual)
    }

    private companion object {
        const val TRANSPARENT = 300_000L
        val INITIALIZING = Synchronizer.Status.INITIALIZING
        val NEVER_READY = setOf(Synchronizer.Status.SYNCING)
    }
}
