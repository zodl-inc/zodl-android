package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.PercentDecimal
import co.electriccoin.zcash.ui.common.model.WalletRestoringState
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.provider.NetworkState
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.Connecting
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.Problem
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.UpToDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.testTimeSource
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** The inputs of [walletConnectionStatusFlow], what it emitted, and the steps of its tests, on virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class WalletConnectionStatusTestBase {
    protected val snapshots = MutableStateFlow<WalletSnapshot?>(null)
    protected val network = MutableStateFlow(NetworkState.ONLINE)
    protected val torEnabled = MutableStateFlow(false)
    protected val foreground = MutableStateFlow(true)
    protected val seen = mutableListOf<WalletConnectionStatus>()

    protected val offline = Problem(ConnectionProblem.OFFLINE)
    protected val serverUnreachable = Problem(ConnectionProblem.SERVER_UNREACHABLE)
    protected val connecting = Connecting(isStillConnecting = false)
    protected val stillConnecting = Connecting(isStillConnecting = true)

    protected fun snapshot(
        status: Synchronizer.Status,
        isChainTipFresh: Boolean,
        progress: Float = 0.5f,
    ) = WalletSnapshot(
        status = status,
        progress = PercentDecimal(progress),
        synchronizerError = null,
        isSpendable = true,
        restoringState = WalletRestoringState.SYNCING,
        isChainTipFresh = isChainTipFresh,
    )

    protected val reachedSyncing = snapshot(Synchronizer.Status.SYNCING, isChainTipFresh = true)
    protected val reachedSynced = snapshot(Synchronizer.Status.SYNCED, isChainTipFresh = true)
    protected val staleSyncing = snapshot(Synchronizer.Status.SYNCING, isChainTipFresh = false)
    protected val staleSynced = snapshot(Synchronizer.Status.SYNCED, isChainTipFresh = false)
    protected val disconnected = snapshot(Synchronizer.Status.DISCONNECTED, isChainTipFresh = true)
    protected val staleDisconnected = snapshot(Synchronizer.Status.DISCONNECTED, isChainTipFresh = false)
    protected val initializing = snapshot(Synchronizer.Status.INITIALIZING, isChainTipFresh = false)

    protected fun TestScope.start() {
        backgroundScope.launch {
            walletConnectionStatusFlow(snapshots, network, torEnabled, foreground, testTimeSource)
                .collect { seen += it }
        }
        runCurrent()
    }

    /** Advances virtual time to [millis] since the start of the test and runs everything due by then. */
    protected fun TestScope.at(millis: Long) {
        advanceTimeBy(millis - currentTime)
        runCurrent()
    }

    /** Asserts that the status turns into [status] at [millis] and not a millisecond earlier. */
    protected fun TestScope.assertTurnsInto(
        status: WalletConnectionStatus,
        millis: Long
    ) {
        runCurrent()
        val before = latest
        at(millis - 1)
        assertEquals(before, latest, "just before $millis ms")
        assertNotEquals(status, latest, "just before $millis ms")
        at(millis)
        assertEquals(status, latest, "at $millis ms")
    }

    protected val latest get() = seen.last()

    protected fun TestScope.leave() {
        foreground.value = false
        runCurrent()
    }

    protected fun TestScope.comeBack() {
        foreground.value = true
        runCurrent()
    }

    protected fun TestScope.startUpToDate() {
        snapshots.value = reachedSynced
        start()
        assertEquals(UpToDate, latest)
    }
}
