package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class GetIsWalletSyncingUseCaseTest {
    private val snapshot = MutableStateFlow<WalletSnapshot?>(null)
    private val useCase =
        GetIsWalletSyncingUseCase(mockk<WalletSnapshotDataSource> { every { observe() } returns snapshot })

    @Test
    fun `only the SYNCING status counts and each change is emitted once`() =
        runTest {
            val seen = mutableListOf<Boolean>()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
            val job = useCase.observe().onEach { seen += it }.launchIn(scope)
            snapshot.value = snapshot(Synchronizer.Status.SYNCING)
            snapshot.value = snapshot(Synchronizer.Status.SYNCING)
            snapshot.value = snapshot(Synchronizer.Status.SYNCED)
            snapshot.value = snapshot(Synchronizer.Status.DISCONNECTED)
            snapshot.value = snapshot(Synchronizer.Status.SYNCING)

            assertEquals(listOf(false, true, false, true), seen)
            job.cancel()
        }

    private fun snapshot(status: Synchronizer.Status): WalletSnapshot =
        mockk { every { this@mockk.status } returns status }
}
