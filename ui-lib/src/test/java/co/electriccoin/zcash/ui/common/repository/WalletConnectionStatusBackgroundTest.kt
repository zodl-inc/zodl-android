package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.ui.common.provider.NetworkState
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.CatchingUp
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.Pending
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.Reconnecting
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.SyncRunning
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.UpToDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * MOB-2338: what [walletConnectionStatusFlow] does while the app is in the background and when it returns: the status
 * holds, no timer advances, and a server that is not reached gets a new attempt.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WalletConnectionStatusBackgroundTest : WalletConnectionStatusTestBase() {
    private fun TestScope.leaveSyncedWithinTheGrace() {
        startUpToDate()
        network.value = NetworkState.NONE
        at(1_000)
        network.value = NetworkState.ONLINE
        at(5_000)
        leave()
    }

    @Test
    fun `a launch left while connecting connects from zero on the return`() =
        runTest {
            snapshots.value = staleSyncing
            start()
            at(3_000)
            assertEquals(connecting, latest)
            leave()
            at(603_000)
            assertEquals(connecting, latest, "the status holds in the background")

            comeBack()
            assertEquals(Pending, latest)
            assertTurnsInto(connecting, 605_000)
            assertTurnsInto(stillConnecting, 618_000)
            assertTurnsInto(serverUnreachable, 633_000)
        }

    @Test
    fun `a server problem left on screen starts a new mid-session attempt while the tip is fresh`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            at(10_000)
            assertEquals(serverUnreachable, latest)
            leave()
            at(60_000)
            assertEquals(serverUnreachable, latest)

            comeBack()
            assertEquals(Pending, latest)
            assertTurnsInto(Reconnecting, 65_000)
            assertTurnsInto(serverUnreachable, 70_000)
        }

    @Test
    fun `a server problem left on screen connects anew once the tip is stale`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            at(10_000)
            leave()
            at(600_000)
            comeBack()
            assertEquals(Pending, latest)
            at(601_999)
            assertEquals(Pending, latest)

            snapshots.value = staleDisconnected
            at(602_000)
            assertEquals(connecting, latest)
            assertTurnsInto(stillConnecting, 615_000)
            assertTurnsInto(serverUnreachable, 630_000)
        }

    @Test
    fun `a wallet left offline reconnects when the network came back while it was away`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            network.value = NetworkState.NONE
            at(1_000)
            assertEquals(offline, latest)
            leave()
            at(100_000)
            network.value = NetworkState.ONLINE
            at(200_000)
            assertEquals(offline, latest)

            comeBack()
            assertEquals(Reconnecting, latest)
            assertTurnsInto(serverUnreachable, 235_000)
        }

    @Test
    fun `a reconnect grace does not run out in the background`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            network.value = NetworkState.NONE
            at(1_000)
            network.value = NetworkState.ONLINE
            at(5_000)
            leave()
            at(300_000)
            assertEquals(Reconnecting, latest)
            assertFalse(serverUnreachable in seen)

            comeBack()
            assertEquals(Reconnecting, latest)
            assertTurnsInto(serverUnreachable, 335_000)
        }

    @Test
    fun `a late report after the return waits out a grace that was running when the app was left`() =
        runTest {
            startUpToDate()
            network.value = NetworkState.NONE
            at(1_000)
            network.value = NetworkState.ONLINE
            at(5_000)
            leave()
            at(60_000)
            comeBack()
            assertEquals(UpToDate, latest)
            at(63_000)
            snapshots.value = disconnected
            runCurrent()
            assertEquals(Reconnecting, latest)
            assertTurnsInto(serverUnreachable, 95_000)
        }

    @Test
    fun `a running reconnect grace gives way to a new connect once the tip is stale`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            network.value = NetworkState.NONE
            at(1_000)
            network.value = NetworkState.ONLINE
            at(5_000)
            leave()
            at(600_000)
            comeBack()
            assertEquals(Reconnecting, latest)
            at(602_000)
            snapshots.value = staleDisconnected
            runCurrent()
            assertEquals(connecting, latest)
            assertTurnsInto(stillConnecting, 615_000)
            assertTurnsInto(serverUnreachable, 630_000)
        }

    @Test
    fun `a synced wallet left within the reconnect grace connects anew once the tip is stale`() =
        runTest {
            leaveSyncedWithinTheGrace()
            at(3_600_000)
            comeBack()
            assertEquals(UpToDate, latest)
            at(3_602_000)
            snapshots.value = staleSynced
            runCurrent()
            assertEquals(connecting, latest)
            snapshots.value = staleSyncing
            assertTurnsInto(stillConnecting, 3_615_000)
            assertTurnsInto(serverUnreachable, 3_630_000)
            assertEquals(listOf(Pending, UpToDate, offline, UpToDate), seen.take(4))
            assertFalse(Reconnecting in seen)
        }

    @Test
    fun `a network change over the snapshot from before the stop proves nothing about the tip`() =
        runTest {
            leaveSyncedWithinTheGrace()
            at(600_000)
            comeBack()
            at(601_000)
            network.value = NetworkState.UNCONFIRMED
            at(601_500)
            network.value = NetworkState.ONLINE
            at(602_000)
            assertEquals(UpToDate, latest)
            snapshots.value = staleSyncing
            runCurrent()
            assertEquals(connecting, latest)
        }

    @Test
    fun `a wallet left offline keeps its reconnect when the tip turns out stale`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            network.value = NetworkState.NONE
            at(1_000)
            leave()
            at(100_000)
            network.value = NetworkState.ONLINE
            at(600_000)
            comeBack()
            assertEquals(Reconnecting, latest)
            at(602_000)
            snapshots.value = staleSyncing
            assertTurnsInto(serverUnreachable, 635_000)
        }

    @Test
    fun `a network lost and back after the return reconnects, whatever the tip says next`() =
        runTest {
            startUpToDate()
            leave()
            at(600_000)
            comeBack()
            at(600_500)
            network.value = NetworkState.NONE
            at(601_000)
            network.value = NetworkState.ONLINE
            at(602_000)
            snapshots.value = staleSyncing
            runCurrent()
            assertEquals(Reconnecting, latest)
            assertTurnsInto(serverUnreachable, 636_000)
        }

    @Test
    fun `after a short stop a wallet that reached its server treats a later swap as a new one`() =
        runTest {
            startUpToDate()
            at(10_000)
            leave()
            at(20_000)
            comeBack()
            at(22_000)
            snapshots.value = reachedSyncing
            at(23_000)
            snapshots.value = reachedSynced
            at(60_000)
            assertEquals(UpToDate, latest)

            snapshots.value = staleSyncing
            runCurrent()
            assertEquals(Pending, latest)
            assertTurnsInto(connecting, 62_000)
            assertTurnsInto(stillConnecting, 75_000)
        }

    @Test
    fun `a synchronizer swap before anything else changed is not taken for a stale tip after the stop`() =
        runTest {
            startUpToDate()
            leave()
            at(20_000)
            comeBack()
            at(60_000)
            snapshots.value = initializing
            runCurrent()
            assertEquals(Pending, latest)
            snapshots.value = staleSyncing
            assertTurnsInto(connecting, 62_000)
        }

    @Test
    fun `a synchronizer swap in an outage after a short stop keeps the ladder`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            at(1_000)
            leave()
            at(20_000)
            comeBack()
            assertTurnsInto(Reconnecting, 25_000)
            at(27_000)
            snapshots.value = initializing
            at(28_000)
            snapshots.value = staleSyncing
            assertTurnsInto(serverUnreachable, 30_000)
        }

    @Test
    fun `a reconnect grace that was over when the app was left does not start again`() =
        runTest {
            startUpToDate()
            network.value = NetworkState.NONE
            at(1_000)
            network.value = NetworkState.ONLINE
            at(40_000)
            leave()
            at(60_000)
            comeBack()
            assertEquals(UpToDate, latest)
            at(63_000)
            snapshots.value = disconnected
            runCurrent()
            assertEquals(Pending, latest)
            assertTurnsInto(Reconnecting, 68_000)
            assertTurnsInto(serverUnreachable, 73_000)
        }

    @Test
    fun `a network lost in the background is offline at once on the return`() =
        runTest {
            startUpToDate()
            leave()
            at(10_000)
            network.value = NetworkState.NONE
            at(20_000)
            assertEquals(UpToDate, latest)

            comeBack()
            assertEquals(offline, latest)
        }

    @Test
    fun `a headless start leaves the whole launch ladder to the first foreground`() =
        runTest {
            foreground.value = false
            snapshots.value = initializing
            start()
            at(600_000)
            snapshots.value = staleSyncing
            at(700_000)
            assertEquals(listOf<WalletConnectionStatus>(Pending), seen)

            comeBack()
            assertEquals(Pending, latest)
            assertTurnsInto(connecting, 702_000)
            assertTurnsInto(stillConnecting, 715_000)
            assertTurnsInto(serverUnreachable, 730_000)
        }

    @Test
    fun `a headless start that synced is up to date on the first foreground`() =
        runTest {
            foreground.value = false
            start()
            at(10_000)
            snapshots.value = reachedSynced
            at(20_000)
            assertEquals(listOf<WalletConnectionStatus>(Pending), seen)

            comeBack()
            assertEquals(UpToDate, latest)
        }

    @Test
    fun `a catch-up keeps the rest of its delay across the background`() =
        runTest {
            startUpToDate()
            snapshots.value = reachedSyncing
            at(1_000)
            leave()
            at(100_000)
            comeBack()
            assertEquals(CatchingUp, latest)
            assertTurnsInto(SyncRunning, 103_000)
        }

    @Test
    fun `a catch-up that began in the background gets its whole delay`() =
        runTest {
            startUpToDate()
            leave()
            at(50_000)
            snapshots.value = reachedSyncing
            at(100_000)
            assertEquals(UpToDate, latest)

            comeBack()
            assertEquals(CatchingUp, latest)
            assertTurnsInto(SyncRunning, 104_000)
        }

    @Test
    fun `a running sync is still there on the return`() =
        runTest {
            snapshots.value = reachedSyncing
            start()
            at(5_000)
            assertEquals(SyncRunning, latest)
            leave()
            at(600_000)
            comeBack()
            assertEquals(listOf(Pending, SyncRunning), seen)
        }

    @Test
    fun `the unconfirmed grace counts foreground time only`() =
        runTest {
            network.value = NetworkState.UNCONFIRMED
            snapshots.value = initializing
            start()
            at(12_000)
            leave()
            at(100_000)
            assertEquals(connecting, latest)
            comeBack()
            assertTurnsInto(connecting, 102_000)
            assertTurnsInto(offline, 108_000)
        }

    @Test
    fun `several trips to the background add up`() =
        runTest {
            snapshots.value = reachedSyncing
            start()
            for (minute in 1..3) {
                at(minute * 60_000L - 59_000)
                leave()
                at(minute * 60_000L)
                comeBack()
            }
            assertEquals(listOf<WalletConnectionStatus>(Pending), seen)
            assertTurnsInto(SyncRunning, 181_000)
        }

    @Test
    fun `removing the wallet in the background clears everything`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            at(10_000)
            leave()
            at(20_000)
            snapshots.value = null
            runCurrent()
            assertEquals(Pending, latest)
            snapshots.value = initializing
            at(30_000)
            assertEquals(Pending, latest)

            comeBack()
            assertTurnsInto(connecting, 32_000)
        }
}
