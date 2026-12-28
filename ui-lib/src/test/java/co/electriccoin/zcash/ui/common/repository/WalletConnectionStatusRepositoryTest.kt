package co.electriccoin.zcash.ui.common.repository

import androidx.lifecycle.Lifecycle
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.PercentDecimal
import co.electriccoin.zcash.ui.common.model.WalletRestoringState
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProviderImpl
import co.electriccoin.zcash.ui.common.provider.NetworkState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

/**
 * MOB-2338: [WalletConnectionStatusRepositoryImpl] feeds [walletConnectionStatusFlow] from its sources and derives
 * `problem` from the status. Only statuses without a delay are used, so nothing here waits for real time.
 */
class WalletConnectionStatusRepositoryTest {
    private val network = MutableStateFlow(NetworkState.NONE)
    private val applicationState = ApplicationStateProviderImpl()
    private val repository =
        WalletConnectionStatusRepositoryImpl(
            walletSnapshotDataSource = mockk { every { observe() } returns MutableStateFlow(synced) },
            networkConnectivityProvider = mockk { every { observeNetworkState() } returns network },
            isTorEnabledStorageProvider = mockk { every { observe() } returns MutableStateFlow<Boolean?>(null) },
            applicationStateProvider = applicationState,
        )

    @Test
    fun `the status and its problem follow the sources from the first foreground on`() =
        runBlocking {
            withTimeout(30.seconds) {
                assertEquals(WalletConnectionStatus.Pending, repository.status.value)
                assertNull(repository.problem.value)

                repository.init()
                applicationState.onApplicationLifecycleChanged(Lifecycle.Event.ON_START)
                repository.status.first { it == WalletConnectionStatus.Problem(ConnectionProblem.OFFLINE) }
                repository.problem.first { it == ConnectionProblem.OFFLINE }

                network.value = NetworkState.ONLINE
                repository.status.first { it == WalletConnectionStatus.UpToDate }
                repository.problem.first { it == null }
            }
            Unit
        }

    private companion object {
        val synced =
            WalletSnapshot(
                status = Synchronizer.Status.SYNCED,
                progress = PercentDecimal.ONE_HUNDRED_PERCENT,
                synchronizerError = null,
                isSpendable = true,
                restoringState = WalletRestoringState.SYNCING,
                isChainTipFresh = true,
            )
    }
}
