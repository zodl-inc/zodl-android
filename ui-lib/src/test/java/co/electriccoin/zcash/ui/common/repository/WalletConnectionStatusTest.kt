package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.Synchronizer
import co.electriccoin.zcash.ui.common.provider.NetworkState
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.CatchingUp
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.Connecting
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.Pending
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.Reconnecting
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.SyncRunning
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.UpToDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * MOB-2338: [walletConnectionStatusFlow] turns the wallet snapshot and the network state into the connection status
 * that Home and the disconnected help sheet show, on virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WalletConnectionStatusTest : WalletConnectionStatusTestBase() {
    @Test
    fun `without a wallet nothing shows and a launch afterwards starts from zero`() =
        runTest {
            start()
            at(60_000)
            assertEquals(listOf<WalletConnectionStatus>(Pending), seen)

            snapshots.value = initializing
            runCurrent()
            assertTurnsInto(connecting, 62_000)
        }

    @Test
    fun `without a wallet and without a network nothing shows either`() =
        runTest {
            network.value = NetworkState.NONE
            start()
            at(60_000)
            assertEquals(listOf<WalletConnectionStatus>(Pending), seen)

            snapshots.value = initializing
            runCurrent()
            assertEquals(offline, latest)
        }

    @Test
    fun `an unconfirmed network counts from the wallet, not from before it`() =
        runTest {
            network.value = NetworkState.UNCONFIRMED
            start()
            at(60_000)
            snapshots.value = initializing
            runCurrent()
            assertTurnsInto(connecting, 62_000)
            at(75_000)
            assertTurnsInto(offline, 80_000)
        }

    @Test
    fun `removing the wallet forgets everything`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            at(10_000)
            assertEquals(serverUnreachable, latest)

            snapshots.value = null
            runCurrent()
            assertEquals(Pending, latest)
            at(20_000)
            snapshots.value = reachedSyncing
            runCurrent()
            assertEquals(Pending, latest, "a new wallet was never up to date, so it is not catching up")
            assertTurnsInto(SyncRunning, 24_000)
        }

    @Test
    fun `at launch connecting climbs to the server problem and holds it until a server is reached`() =
        runTest {
            snapshots.value = initializing
            start()
            assertEquals(Pending, latest)
            at(1_000)
            snapshots.value = staleSyncing
            assertTurnsInto(connecting, 2_000)
            assertTurnsInto(stillConnecting, 15_000)
            assertTurnsInto(serverUnreachable, 30_000)
            at(120_000)
            assertEquals(serverUnreachable, latest)

            snapshots.value = reachedSynced
            runCurrent()
            assertEquals(UpToDate, latest)
        }

    @Test
    fun `a disconnected status with a stale tip is still connecting`() =
        runTest {
            snapshots.value = snapshot(Synchronizer.Status.DISCONNECTED, isChainTipFresh = false)
            start()
            assertTurnsInto(connecting, 2_000)
            assertTurnsInto(stillConnecting, 15_000)
        }

    @Test
    fun `a quick connect and catch-up shows neither connecting nor syncing`() =
        runTest {
            snapshots.value = staleSyncing
            start()
            at(1_000)
            snapshots.value = reachedSyncing
            at(3_000)
            snapshots.value = reachedSynced
            at(60_000)

            assertEquals(listOf(Pending, UpToDate), seen)
        }

    @Test
    fun `reaching a server after connecting shows the sync at once without a gap`() =
        runTest {
            snapshots.value = staleSyncing
            start()
            at(5_000)
            snapshots.value = reachedSyncing
            runCurrent()

            assertEquals(listOf(Pending, connecting, SyncRunning), seen)
        }

    @Test
    fun `the syncing delay counts from the start, connecting included`() =
        runTest {
            snapshots.value = staleSyncing
            start()
            at(1_500)
            snapshots.value = reachedSyncing
            assertTurnsInto(SyncRunning, 4_000)
        }

    @Test
    fun `a brief catch-up of an up-to-date wallet is catching up, a longer one is a sync`() =
        runTest {
            startUpToDate()
            at(10_000)
            snapshots.value = reachedSyncing
            runCurrent()
            assertEquals(CatchingUp, latest)
            at(13_000)
            snapshots.value = reachedSynced
            runCurrent()
            assertEquals(listOf(Pending, UpToDate, CatchingUp, UpToDate), seen)

            at(20_000)
            snapshots.value = reachedSyncing
            runCurrent()
            assertEquals(CatchingUp, latest)
            assertTurnsInto(SyncRunning, 24_000)
        }

    @Test
    fun `progress during a sync does not restart its delay`() =
        runTest {
            startUpToDate()
            snapshots.value = reachedSyncing
            at(2_000)
            snapshots.value = snapshot(Synchronizer.Status.SYNCING, isChainTipFresh = true, progress = 0.7f)
            assertTurnsInto(SyncRunning, 4_000)
        }

    @Test
    fun `a sync right after a short outage is not a catch-up`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            at(1_000)
            snapshots.value = reachedSyncing
            runCurrent()
            assertEquals(Pending, latest)
            assertTurnsInto(SyncRunning, 4_000)
            assertFalse(CatchingUp in seen)
        }

    @Test
    fun `an outage during a catch-up ends it`() =
        runTest {
            startUpToDate()
            snapshots.value = reachedSyncing
            at(1_000)
            snapshots.value = disconnected
            at(2_000)
            snapshots.value = reachedSyncing
            runCurrent()
            assertEquals(Pending, latest)
        }

    @Test
    fun `a mid-session outage reconnects, then blames the server and holds until it is reached`() =
        runTest {
            startUpToDate()
            at(10_000)
            snapshots.value = disconnected
            runCurrent()
            assertEquals(Pending, latest)
            assertTurnsInto(Reconnecting, 15_000)
            assertTurnsInto(serverUnreachable, 20_000)
            at(130_000)
            assertEquals(serverUnreachable, latest)
            assertFalse(seen.any { it is Connecting }, "a mid-session outage never reads as connecting")

            snapshots.value = reachedSyncing
            runCurrent()
            assertEquals(SyncRunning, latest, "the wallet has been behind for longer than the syncing delay")
        }

    @Test
    fun `a synchronizer swap inside a mid-session outage neither restarts nor changes the ladder`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            at(3_000)
            snapshots.value = initializing
            assertTurnsInto(Reconnecting, 5_000)
            at(7_000)
            snapshots.value = staleSyncing
            assertTurnsInto(serverUnreachable, 10_000)
            snapshots.value = initializing
            at(60_000)

            assertEquals(listOf(Pending, UpToDate, Pending, Reconnecting, serverUnreachable), seen)
        }

    @Test
    fun `a status change inside a launch keeps the connecting ladder`() =
        runTest {
            snapshots.value = initializing
            start()
            at(10_000)
            snapshots.value = disconnected
            assertTurnsInto(stillConnecting, 15_000)
            assertTurnsInto(serverUnreachable, 30_000)
        }

    @Test
    fun `a new synchronizer of an up-to-date wallet connects`() =
        runTest {
            startUpToDate()
            at(10_000)
            snapshots.value = initializing
            assertTurnsInto(connecting, 12_000)
        }

    @Test
    fun `a resume with a stale tip connects, whatever the retained status`() =
        runTest {
            startUpToDate()
            at(10_000)
            snapshots.value = staleSynced
            runCurrent()
            assertEquals(Pending, latest)
            assertTurnsInto(connecting, 12_000)
            assertTurnsInto(stillConnecting, 25_000)
            assertTurnsInto(serverUnreachable, 40_000)
        }

    @Test
    fun `a stopped synchronizer has not reached a server`() =
        runTest {
            startUpToDate()
            snapshots.value = snapshot(Synchronizer.Status.STOPPED, isChainTipFresh = true)
            runCurrent()
            assertEquals(Pending, latest)
            assertTurnsInto(Reconnecting, 5_000)
        }

    @Test
    fun `no network is offline at once, whatever the synchronizer says`() =
        runTest {
            startUpToDate()
            for (snapshot in listOf(reachedSynced, reachedSyncing, disconnected, initializing)) {
                snapshots.value = snapshot
                network.value = NetworkState.NONE
                runCurrent()
                assertEquals(offline, latest, "${snapshot.status}")
                network.value = NetworkState.ONLINE
                runCurrent()
            }
        }

    @Test
    fun `the network returning to a wallet that is still synced shows nothing in between`() =
        runTest {
            startUpToDate()
            network.value = NetworkState.NONE
            at(60_000)
            network.value = NetworkState.ONLINE
            runCurrent()
            assertEquals(listOf(Pending, UpToDate, offline, UpToDate), seen)
        }

    @Test
    fun `an unconfirmed network is offline only after its grace`() =
        runTest {
            startUpToDate()
            at(10_000)
            network.value = NetworkState.UNCONFIRMED
            snapshots.value = disconnected
            assertTurnsInto(Reconnecting, 15_000)
            assertTurnsInto(offline, 30_000)
        }

    @Test
    fun `an unconfirmed network at launch stops at still connecting, then reads offline`() =
        runTest {
            network.value = NetworkState.UNCONFIRMED
            snapshots.value = initializing
            start()
            assertTurnsInto(connecting, 2_000)
            assertTurnsInto(stillConnecting, 15_000)
            assertTurnsInto(offline, 20_000)
            at(60_000)
            assertEquals(offline, latest)
        }

    @Test
    fun `an unconfirmed network never blames the server`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            at(9_000)
            network.value = NetworkState.UNCONFIRMED
            at(28_999)
            assertEquals(Reconnecting, latest)
            assertFalse(serverUnreachable in seen)

            at(29_000)
            assertEquals(offline, latest)
        }

    @Test
    fun `a network confirmed late in the episode blames the server at once`() =
        runTest {
            network.value = NetworkState.UNCONFIRMED
            startUpToDate()
            snapshots.value = disconnected
            at(12_000)
            assertEquals(Reconnecting, latest)
            network.value = NetworkState.ONLINE
            runCurrent()
            assertEquals(serverUnreachable, latest)
        }

    @Test
    fun `an unconfirmed network over which the wallet makes progress shows no problem`() =
        runTest {
            network.value = NetworkState.UNCONFIRMED
            startUpToDate()
            at(60_000)
            snapshots.value = reachedSyncing
            at(62_000)
            snapshots.value = reachedSynced
            at(90_000)
            assertEquals(listOf(Pending, UpToDate, CatchingUp, UpToDate), seen)

            snapshots.value = disconnected
            assertTurnsInto(Reconnecting, 95_000)
            assertTurnsInto(offline, 110_000)
        }

    @Test
    fun `an interruption restarts the unconfirmed grace`() =
        runTest {
            network.value = NetworkState.UNCONFIRMED
            snapshots.value = initializing
            start()
            at(19_000)
            network.value = NetworkState.ONLINE
            at(19_500)
            network.value = NetworkState.UNCONFIRMED
            assertTurnsInto(offline, 39_500)
        }

    @Test
    fun `the network returning reconnects at once and blames the server after its grace`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            network.value = NetworkState.NONE
            at(100_000)
            network.value = NetworkState.ONLINE
            runCurrent()
            assertEquals(Reconnecting, latest)
            assertTurnsInto(serverUnreachable, 135_000)
        }

    @Test
    fun `with Tor on the network returning waits longer, as read when it returned`() =
        runTest {
            startUpToDate()
            torEnabled.value = true
            snapshots.value = disconnected
            network.value = NetworkState.NONE
            at(100_000)
            network.value = NetworkState.ONLINE
            at(110_000)
            torEnabled.value = false
            runCurrent()
            assertEquals(Reconnecting, latest)
            assertTurnsInto(serverUnreachable, 175_000)
        }

    @Test
    fun `a network that returns unconfirmed first keeps one reconnect`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            network.value = NetworkState.NONE
            at(10_000)
            network.value = NetworkState.UNCONFIRMED
            runCurrent()
            assertEquals(Reconnecting, latest)
            at(12_000)
            network.value = NetworkState.ONLINE
            assertTurnsInto(serverUnreachable, 45_000)
        }

    @Test
    fun `a network confirmed after reading offline is a reconnect too`() =
        runTest {
            network.value = NetworkState.UNCONFIRMED
            snapshots.value = initializing
            start()
            at(25_000)
            assertEquals(offline, latest)
            network.value = NetworkState.ONLINE
            runCurrent()
            assertEquals(Reconnecting, latest)
            assertTurnsInto(serverUnreachable, 60_000)
        }

    @Test
    fun `a second drop within the reconnect wait starts a new one`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            network.value = NetworkState.NONE
            at(10_000)
            network.value = NetworkState.ONLINE
            at(30_000)
            network.value = NetworkState.NONE
            runCurrent()
            assertEquals(offline, latest)
            at(40_000)
            network.value = NetworkState.ONLINE
            runCurrent()
            assertEquals(Reconnecting, latest)
            assertTurnsInto(serverUnreachable, 75_000)
        }

    @Test
    fun `an unconfirmed network counts again from each loss of the server`() =
        runTest {
            network.value = NetworkState.UNCONFIRMED
            startUpToDate()
            snapshots.value = disconnected
            at(15_000)
            snapshots.value = reachedSynced
            at(16_000)
            snapshots.value = disconnected
            assertTurnsInto(Reconnecting, 21_000)
            assertTurnsInto(offline, 36_000)
        }

    @Test
    fun `a late report of a short outage while syncing waits out the reconnect grace`() =
        runTest {
            snapshots.value = reachedSyncing
            start()
            at(10_000)
            network.value = NetworkState.NONE
            at(18_000)
            assertEquals(offline, latest)
            network.value = NetworkState.ONLINE
            at(20_999)
            assertEquals(SyncRunning, latest, "no message is forced while the synchronizer says syncing")

            snapshots.value = disconnected
            at(21_000)
            assertEquals(Reconnecting, latest)
            at(39_000)
            snapshots.value = reachedSyncing
            runCurrent()
            assertEquals(listOf(Pending, SyncRunning, offline, SyncRunning, Reconnecting, SyncRunning), seen)
        }

    @Test
    fun `a late report of a short outage while synced blames the server a grace after the return`() =
        runTest {
            startUpToDate()
            at(10_000)
            network.value = NetworkState.NONE
            at(18_000)
            network.value = NetworkState.ONLINE
            at(21_000)
            assertEquals(UpToDate, latest)

            snapshots.value = disconnected
            runCurrent()
            assertEquals(Reconnecting, latest)
            assertTurnsInto(serverUnreachable, 53_000)
        }

    @Test
    fun `with Tor on a late report waits out the longer grace`() =
        runTest {
            torEnabled.value = true
            snapshots.value = reachedSyncing
            start()
            network.value = NetworkState.NONE
            at(8_000)
            network.value = NetworkState.ONLINE
            at(50_000)
            snapshots.value = disconnected
            runCurrent()
            assertEquals(Reconnecting, latest)
            assertTurnsInto(serverUnreachable, 83_000)
        }

    @Test
    fun `a loss that starts after the reconnect grace is an ordinary mid-session one`() =
        runTest {
            startUpToDate()
            network.value = NetworkState.NONE
            at(8_000)
            network.value = NetworkState.ONLINE
            at(43_000)
            snapshots.value = disconnected
            runCurrent()
            assertEquals(Pending, latest)
            assertTurnsInto(Reconnecting, 48_000)
            assertTurnsInto(serverUnreachable, 53_000)
        }

    @Test
    fun `a server reached and lost again within the grace keeps counting from the return`() =
        runTest {
            startUpToDate()
            snapshots.value = disconnected
            network.value = NetworkState.NONE
            at(10_000)
            network.value = NetworkState.ONLINE
            at(15_000)
            snapshots.value = reachedSynced
            runCurrent()
            assertEquals(UpToDate, latest)
            at(25_000)
            snapshots.value = disconnected
            runCurrent()
            assertEquals(Reconnecting, latest)
            assertTurnsInto(serverUnreachable, 45_000)
        }

    @Test
    fun `another offline period starts the grace over for a late report too`() =
        runTest {
            startUpToDate()
            network.value = NetworkState.NONE
            at(10_000)
            network.value = NetworkState.ONLINE
            at(30_000)
            network.value = NetworkState.NONE
            at(40_000)
            network.value = NetworkState.ONLINE
            at(50_000)
            snapshots.value = disconnected
            runCurrent()
            assertEquals(Reconnecting, latest)
            assertTurnsInto(serverUnreachable, 75_000)
        }

    @Test
    fun `a server reached over an unconfirmed network is not a returned network`() =
        runTest {
            network.value = NetworkState.UNCONFIRMED
            snapshots.value = initializing
            start()
            at(25_000)
            assertEquals(offline, latest)
            snapshots.value = reachedSynced
            at(30_000)
            assertEquals(UpToDate, latest)

            snapshots.value = disconnected
            runCurrent()
            assertEquals(Pending, latest)
            assertTurnsInto(Reconnecting, 35_000)
        }

    @Test
    fun `the reconnect graces are those of the reconnect constants`() {
        assertEquals(RECONNECT_GRACE, reconnectGraceFor(isTorEnabled = false))
        assertEquals(RECONNECT_GRACE_WITH_TOR, reconnectGraceFor(isTorEnabled = true))
    }
}
