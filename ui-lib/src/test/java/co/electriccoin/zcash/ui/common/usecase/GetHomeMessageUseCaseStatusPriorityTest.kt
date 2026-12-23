package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.PercentDecimal
import co.electriccoin.zcash.ui.common.model.SynchronizerError
import co.electriccoin.zcash.ui.common.model.WalletRestoringState
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.repository.ConnectionProblem
import co.electriccoin.zcash.ui.common.repository.HomeMessageData
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus
import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * MOB-2338: [walletStatusMessageFor] picks the connection, error or sync message.
 */
class GetHomeMessageUseCaseStatusPriorityTest {
    private fun snapshot(
        status: Synchronizer.Status = Synchronizer.Status.SYNCING,
        restoringState: WalletRestoringState = WalletRestoringState.SYNCING,
        synchronizerError: SynchronizerError? = null,
    ) = WalletSnapshot(
        status = status,
        progress = PercentDecimal(0.25f),
        synchronizerError = synchronizerError,
        isSpendable = true,
        restoringState = restoringState,
        isChainTipFresh = true,
    )

    private val errorSnapshot = snapshot(synchronizerError = SynchronizerError.Critical(cause = null))

    private fun statusMessage(
        connection: WalletConnectionStatus,
        snapshot: WalletSnapshot? = snapshot(),
        isTorEnabled: Boolean = false,
    ) = walletStatusMessageFor(
        connection = connection,
        snapshot = snapshot,
        someBalance = true,
        isTorEnabled = isTorEnabled,
    )

    @Test
    fun `a connection problem outranks a synchronizer error`() {
        for (problem in ConnectionProblem.entries) {
            assertEquals(
                HomeMessageData.Disconnected(problem),
                statusMessage(WalletConnectionStatus.Problem(problem), errorSnapshot)
            )
        }
    }

    @Test
    fun `a synchronizer error shows at once and outranks connecting, reconnecting and the sync`() {
        val connections =
            listOf(
                WalletConnectionStatus.Pending,
                WalletConnectionStatus.Connecting(isStillConnecting = false),
                WalletConnectionStatus.Reconnecting,
                WalletConnectionStatus.SyncRunning,
                WalletConnectionStatus.CatchingUp,
                WalletConnectionStatus.UpToDate,
            )
        for (connection in connections) {
            assertIs<HomeMessageData.Error>(statusMessage(connection, errorSnapshot), "$connection")
        }
    }

    @Test
    fun `a processor error caused by cancellation is not shown`() {
        val cancelled = snapshot(synchronizerError = SynchronizerError.Processor(CancellationException()))
        assertNull(statusMessage(WalletConnectionStatus.Pending, cancelled))
        assertEquals(HomeMessageData.Reconnecting, statusMessage(WalletConnectionStatus.Reconnecting, cancelled))
    }

    @Test
    fun `connecting carries whether it goes over Tor`() {
        assertEquals(
            HomeMessageData.Connecting(isStillConnecting = false, isOverTor = false),
            statusMessage(WalletConnectionStatus.Connecting(isStillConnecting = false), isTorEnabled = false)
        )
        assertEquals(
            HomeMessageData.Connecting(isStillConnecting = true, isOverTor = true),
            statusMessage(WalletConnectionStatus.Connecting(isStillConnecting = true), isTorEnabled = true)
        )
    }

    @Test
    fun `reconnecting is shown as such`() {
        assertEquals(HomeMessageData.Reconnecting, statusMessage(WalletConnectionStatus.Reconnecting))
    }

    @Test
    fun `a running sync shows restoring, resyncing or syncing by the restoring state`() {
        val running = WalletConnectionStatus.SyncRunning
        assertIs<HomeMessageData.Restoring>(
            statusMessage(running, snapshot(restoringState = WalletRestoringState.RESTORING))
        )
        assertIs<HomeMessageData.Resyncing>(
            statusMessage(running, snapshot(restoringState = WalletRestoringState.RESYNCING))
        )
        assertIs<HomeMessageData.Syncing>(
            statusMessage(running, snapshot(restoringState = WalletRestoringState.SYNCING))
        )
        assertIs<HomeMessageData.Syncing>(
            statusMessage(running, snapshot(restoringState = WalletRestoringState.NONE))
        )
    }

    @Test
    fun `nothing is shown while pending, catching up, up to date, or without a snapshot`() {
        assertNull(statusMessage(WalletConnectionStatus.Pending))
        assertNull(statusMessage(WalletConnectionStatus.CatchingUp))
        assertNull(statusMessage(WalletConnectionStatus.UpToDate, snapshot(status = Synchronizer.Status.SYNCED)))
        assertNull(statusMessage(WalletConnectionStatus.SyncRunning, snapshot = null))
    }
}
