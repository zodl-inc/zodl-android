package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.Synchronizer
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.provider.NetworkConnectivityProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * What the wallet's connection to its server looks like to the user, with the delays of `WalletStatusTimings.kt`
 * already applied: a state that has not lasted its delay yet reads as [Pending].
 */
sealed interface WalletConnectionStatus {
    /** Nothing to show: a delay is still running, or the wallet has not started yet. */
    data object Pending : WalletConnectionStatus

    /** The device has no network with internet capability. */
    data object NoInternet : WalletConnectionStatus

    /** No server reached yet in this process; [isStillConnecting] once that has lasted the longer delay. */
    data class Connecting(
        val isStillConnecting: Boolean
    ) : WalletConnectionStatus

    /** A server was reached earlier in this process, but none is reached now. */
    data object Reconnecting : WalletConnectionStatus

    /** No server reached for long enough to call the wallet disconnected; held until a server is reached. */
    data object Disconnected : WalletConnectionStatus

    /** A server is reached and the wallet has been catching up for long enough to show its progress. */
    data object SyncRunning : WalletConnectionStatus

    /** A server is reached and the wallet is synced. */
    data object UpToDate : WalletConnectionStatus
}

interface WalletConnectionStatusRepository {
    val status: StateFlow<WalletConnectionStatus>

    fun init()
}

class WalletConnectionStatusRepositoryImpl(
    private val walletSnapshotDataSource: WalletSnapshotDataSource,
    private val networkConnectivityProvider: NetworkConnectivityProvider,
) : WalletConnectionStatusRepository {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    /**
     * Whether any synchronizer of this process has reached a server. It survives synchronizer swaps, so a server
     * switch or a restart after the first contact reads as reconnecting rather than as a fresh launch.
     */
    private val hasEverReachedServer = MutableStateFlow(false)

    override val status = MutableStateFlow<WalletConnectionStatus>(WalletConnectionStatus.Pending)

    override fun init() {
        walletConnectionStatusFlow(
            snapshots = walletSnapshotDataSource.observe(),
            hasNetwork = networkConnectivityProvider.observeHasNetwork(),
            hasEverReachedServer = hasEverReachedServer,
        ).onEach { next -> status.update { next } }
            .launchIn(scope)
    }
}

private enum class UnreachableEpisode {
    /** No server reached yet in this process. */
    LAUNCH,

    /** A server was reached earlier in this process. */
    MID_SESSION
}

private data class ConnectionInputs(
    val hasNetwork: Boolean,
    /** Null while a server is reached, and while the device has no network: offline time does not count. */
    val unreachableEpisode: UnreachableEpisode?,
    val isUpToDate: Boolean,
)

/**
 * Whether [this] snapshot shows a server reached: a running synchronizer that has obtained the chain tip from a
 * server ([WalletSnapshot.isChainTipFresh]) and does not report itself disconnected. A missing snapshot, or one
 * still starting or stopped, has not reached one.
 */
internal fun WalletSnapshot?.isServerReached(): Boolean =
    this != null &&
        isChainTipFresh &&
        (status == Synchronizer.Status.SYNCING || status == Synchronizer.Status.SYNCED)

/**
 * The [WalletConnectionStatus] of [snapshots] and [hasNetwork], with the delays of `WalletStatusTimings.kt`.
 *
 * The unreachable timer runs while the device has a network and no server is reached; a synchronizer swap does not
 * restart it (a Disconnected status stays until a server is really reached), while losing the network does. Which
 * ladder it climbs is decided by [hasEverReachedServer], latched here the first time a server is reached. The syncing
 * timer counts from the start of the not-up-to-date episode, so a wallet that showed Connecting and then reaches a
 * server while still behind goes straight to [WalletConnectionStatus.SyncRunning].
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun walletConnectionStatusFlow(
    snapshots: Flow<WalletSnapshot?>,
    hasNetwork: Flow<Boolean>,
    hasEverReachedServer: MutableStateFlow<Boolean> = MutableStateFlow(false),
): Flow<WalletConnectionStatus> =
    channelFlow {
        val inputs =
            combine(snapshots, hasNetwork) { snapshot, isNetworkAvailable ->
                val isReached = snapshot.isServerReached()
                if (isReached) hasEverReachedServer.update { true }
                ConnectionInputs(
                    hasNetwork = isNetworkAvailable,
                    unreachableEpisode =
                        when {
                            !isNetworkAvailable || isReached -> null
                            hasEverReachedServer.value -> UnreachableEpisode.MID_SESSION
                            else -> UnreachableEpisode.LAUNCH
                        },
                    isUpToDate = isReached && snapshot?.status == Synchronizer.Status.SYNCED,
                )
            }.stateIn(this)

        val launchStage =
            inputs
                .map { it.unreachableEpisode == UnreachableEpisode.LAUNCH }
                .stageWhileTrue(
                    listOf(
                        CONNECTING_MESSAGE_DELAY_SECONDS.seconds,
                        STILL_CONNECTING_MESSAGE_DELAY_SECONDS.seconds,
                        LAUNCH_DISCONNECTED_MESSAGE_DELAY_SECONDS.seconds,
                    )
                )
        val midSessionStage =
            inputs
                .map { it.unreachableEpisode == UnreachableEpisode.MID_SESSION }
                .stageWhileTrue(
                    listOf(
                        RECONNECTING_MESSAGE_DELAY_SECONDS.seconds,
                        DISCONNECTED_MESSAGE_DELAY_SECONDS.seconds,
                    )
                )
        val syncStage =
            inputs
                .map { !it.isUpToDate }
                .stageWhileTrue(listOf(SYNCING_MESSAGE_DELAY_SECONDS.seconds))

        combine(inputs, launchStage, midSessionStage, syncStage, ::connectionStatusOf)
            .collect { send(it) }
    }.distinctUntilChanged()

private fun connectionStatusOf(
    inputs: ConnectionInputs,
    launchStage: Int,
    midSessionStage: Int,
    syncStage: Int,
): WalletConnectionStatus =
    when {
        !inputs.hasNetwork -> {
            WalletConnectionStatus.NoInternet
        }

        inputs.unreachableEpisode == UnreachableEpisode.LAUNCH -> {
            when (launchStage) {
                0 -> WalletConnectionStatus.Pending
                1 -> WalletConnectionStatus.Connecting(isStillConnecting = false)
                2 -> WalletConnectionStatus.Connecting(isStillConnecting = true)
                else -> WalletConnectionStatus.Disconnected
            }
        }

        inputs.unreachableEpisode == UnreachableEpisode.MID_SESSION -> {
            when (midSessionStage) {
                0 -> WalletConnectionStatus.Pending
                1 -> WalletConnectionStatus.Reconnecting
                else -> WalletConnectionStatus.Disconnected
            }
        }

        inputs.isUpToDate -> {
            WalletConnectionStatus.UpToDate
        }

        syncStage > 0 -> {
            WalletConnectionStatus.SyncRunning
        }

        else -> {
            WalletConnectionStatus.Pending
        }
    }

/**
 * How many of [stages] have passed since this flow last turned `true`: emits 0 at once on every change, then, while
 * the value stays `true`, `i + 1` when the `i`-th stage is reached. Each stage is measured from the moment the value
 * turned `true`, so [stages] must be ascending. A `false` value stays at 0.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<Boolean>.stageWhileTrue(stages: List<Duration>): Flow<Int> =
    distinctUntilChanged()
        .transformLatest { isActive ->
            emit(0)
            if (isActive) {
                var elapsed = Duration.ZERO
                stages.forEachIndexed { index, stage ->
                    delay(stage - elapsed)
                    elapsed = stage
                    emit(index + 1)
                }
            }
        }
