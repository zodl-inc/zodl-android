package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.PercentDecimal
import co.electriccoin.zcash.ui.common.model.WalletRestoringState
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.Connecting
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.Disconnected
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.NoInternet
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.Pending
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.Reconnecting
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.SyncRunning
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.UpToDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.time.Duration.Companion.seconds

/**
 * MOB-2338: [walletConnectionStatusFlow] turns the wallet snapshot and the network state into the home connection
 * status, with the delays of `WalletStatusTimings.kt`, on virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WalletConnectionStatusTest {
    private val snapshots = MutableStateFlow<WalletSnapshot?>(null)
    private val hasNetwork = MutableStateFlow(true)
    private val seen = mutableListOf<WalletConnectionStatus>()

    private fun snapshot(
        status: Synchronizer.Status,
        isChainTipFresh: Boolean,
    ) = WalletSnapshot(
        status = status,
        progress = PercentDecimal(0.5f),
        synchronizerError = null,
        isSpendable = true,
        restoringState = WalletRestoringState.SYNCING,
        isChainTipFresh = isChainTipFresh,
    )

    private val reachedSyncing = snapshot(Synchronizer.Status.SYNCING, isChainTipFresh = true)
    private val reachedSynced = snapshot(Synchronizer.Status.SYNCED, isChainTipFresh = true)
    private val connecting = snapshot(Synchronizer.Status.SYNCING, isChainTipFresh = false)
    private val disconnected = snapshot(Synchronizer.Status.DISCONNECTED, isChainTipFresh = true)
    private val initializing = snapshot(Synchronizer.Status.INITIALIZING, isChainTipFresh = false)

    private fun TestScope.start() {
        backgroundScope.launch { walletConnectionStatusFlow(snapshots, hasNetwork).collect { seen += it } }
        runCurrent()
    }

    /** Advances virtual time to [millis] since the start of the test and runs everything due by then. */
    private fun TestScope.at(millis: Long) {
        advanceTimeBy(millis - currentTime)
        runCurrent()
    }

    private val latest get() = seen.last()

    /** Reaches a synced wallet at the start, so every later outage is mid-session. */
    private fun TestScope.startReached() {
        snapshots.value = reachedSynced
        start()
        assertEquals(UpToDate, latest)
    }

    @Test
    fun `at launch connecting climbs to disconnected and holds it until a server is reached`() =
        runTest {
            start()
            assertEquals(Pending, latest)

            snapshots.value = initializing
            at(1_999)
            assertEquals(Pending, latest)
            snapshots.value = connecting
            at(2_000)
            assertEquals(Connecting(isStillConnecting = false), latest)
            at(14_999)
            assertEquals(Connecting(isStillConnecting = false), latest)
            at(15_000)
            assertEquals(Connecting(isStillConnecting = true), latest)
            at(29_999)
            assertEquals(Connecting(isStillConnecting = true), latest)
            at(30_000)
            assertEquals(Disconnected, latest)
            at(120_000)
            assertEquals(Disconnected, latest)

            snapshots.value = reachedSynced
            runCurrent()
            assertEquals(UpToDate, latest)
        }

    @Test
    fun `a disconnected status before any server was reached is still connecting`() =
        runTest {
            snapshots.value = snapshot(Synchronizer.Status.DISCONNECTED, isChainTipFresh = false)
            start()
            at(2_000)
            assertEquals(Connecting(isStillConnecting = false), latest)
            at(15_000)
            assertEquals(Connecting(isStillConnecting = true), latest)
        }

    @Test
    fun `a quick connect and catch-up shows neither connecting nor syncing`() =
        runTest {
            snapshots.value = connecting
            start()
            at(1_000)
            snapshots.value = reachedSyncing
            at(2_000)
            snapshots.value = reachedSynced
            at(60_000)

            assertEquals(listOf(Pending, UpToDate), seen)
        }

    @Test
    fun `reaching a server after connecting shows the sync at once without a gap`() =
        runTest {
            snapshots.value = connecting
            start()
            at(2_000)
            assertEquals(Connecting(isStillConnecting = false), latest)
            at(4_000)
            snapshots.value = reachedSyncing
            runCurrent()

            assertEquals(listOf(Pending, Connecting(isStillConnecting = false), SyncRunning), seen)
        }

    @Test
    fun `a mid-session catch-up shows the sync only after its delay`() =
        runTest {
            startReached()
            at(10_000)
            snapshots.value = reachedSyncing
            at(12_999)
            assertEquals(Pending, latest)
            at(13_000)
            assertEquals(SyncRunning, latest)
        }

    @Test
    fun `a mid-session outage reconnects then disconnects and holds until reached`() =
        runTest {
            startReached()
            at(10_000)
            snapshots.value = disconnected
            at(14_999)
            assertEquals(Pending, latest)
            at(15_000)
            assertEquals(Reconnecting, latest)
            at(19_999)
            assertEquals(Reconnecting, latest)
            at(20_000)
            assertEquals(Disconnected, latest)
            at(130_000)
            assertEquals(Disconnected, latest)
            assertFalse(seen.any { it is Connecting }, "a mid-session outage never reads as connecting")

            snapshots.value = reachedSyncing
            runCurrent()
            assertEquals(SyncRunning, latest, "the episode has been behind for longer than the syncing delay")
            snapshots.value = reachedSynced
            runCurrent()
            assertEquals(UpToDate, latest)
        }

    @Test
    fun `a synchronizer swap during an outage keeps disconnected`() =
        runTest {
            startReached()
            snapshots.value = disconnected
            at(10_000)
            assertEquals(Disconnected, latest)
            val shownBeforeSwap = seen.size

            snapshots.value = null
            at(11_000)
            snapshots.value = initializing
            at(12_000)
            snapshots.value = connecting
            at(60_000)

            assertEquals(listOf(Disconnected), seen.drop(shownBeforeSwap - 1))
        }

    @Test
    fun `losing the network shows no internet at once, even over a disconnected status`() =
        runTest {
            startReached()
            snapshots.value = disconnected
            at(10_000)
            assertEquals(Disconnected, latest)

            hasNetwork.value = false
            runCurrent()
            assertEquals(NoInternet, latest)
            at(100_000)
            assertEquals(NoInternet, latest)
        }

    @Test
    fun `the reconnecting timer starts afresh when the network returns`() =
        runTest {
            startReached()
            snapshots.value = disconnected
            at(10_000)
            hasNetwork.value = false
            at(20_000)
            assertEquals(NoInternet, latest)

            hasNetwork.value = true
            runCurrent()
            assertEquals(Pending, latest)
            at(24_999)
            assertEquals(Pending, latest)
            at(25_000)
            assertEquals(Reconnecting, latest)
            at(30_000)
            assertEquals(Disconnected, latest)
        }

    @Test
    fun `no network at launch shows no internet, then connecting once it returns`() =
        runTest {
            hasNetwork.value = false
            snapshots.value = connecting
            start()
            assertEquals(NoInternet, latest)
            at(60_000)
            assertEquals(NoInternet, latest)

            hasNetwork.value = true
            at(61_999)
            assertEquals(Pending, latest)
            at(62_000)
            assertEquals(Connecting(isStillConnecting = false), latest)
        }

    @Test
    fun `a synchronizer that is starting or missing reads as pending, never as the stale status`() =
        runTest {
            startReached()
            snapshots.value = initializing
            runCurrent()
            assertEquals(Pending, latest)

            snapshots.value = null
            runCurrent()
            assertEquals(Pending, latest)
            at(5_000)
            assertEquals(Reconnecting, latest)
        }

    @Test
    fun `a stopped synchronizer has not reached a server`() =
        runTest {
            startReached()
            snapshots.value = snapshot(Synchronizer.Status.STOPPED, isChainTipFresh = true)
            runCurrent()
            assertEquals(Pending, latest)
            at(5_000)
            assertEquals(Reconnecting, latest)
        }

    @Test
    fun `stages are measured from the moment the value turned true`() =
        runTest {
            val active = MutableStateFlow(false)
            val stages = mutableListOf<Int>()
            backgroundScope.launch {
                active
                    .stageWhileTrue(listOf(2.seconds, 5.seconds))
                    .collect { stages += it }
            }
            runCurrent()
            active.value = true
            at(1_999)
            assertEquals(listOf(0, 0), stages)
            at(2_000)
            assertEquals(listOf(0, 0, 1), stages)
            at(5_000)
            assertEquals(listOf(0, 0, 1, 2), stages)
            active.value = false
            runCurrent()
            assertEquals(listOf(0, 0, 1, 2, 0), stages)
        }
}
