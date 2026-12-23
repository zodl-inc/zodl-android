package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.Synchronizer
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.NetworkConnectivityProvider
import co.electriccoin.zcash.ui.common.provider.NetworkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.TimeSource

/**
 * What the wallet's connection to its server looks like to the user, with the delays of `WalletStatusTimings.kt`,
 * [SYNC_NOTICE_DELAY] and [RECONNECT_GRACE] already applied: a state that has not lasted its delay yet reads as
 * [Pending] or [CatchingUp].
 */
sealed interface WalletConnectionStatus {
    /** Nothing to show: there is no wallet, or a delay is still running. */
    data object Pending : WalletConnectionStatus

    /** The wallet can't sync because of [problem]; it stays until the network or the server is back. */
    data class Problem(
        val problem: ConnectionProblem
    ) : WalletConnectionStatus

    /** No server reached yet since the start; [isStillConnecting] once that has lasted the longer delay. */
    data class Connecting(
        val isStillConnecting: Boolean
    ) : WalletConnectionStatus

    /** A server was reached before and is not now, or the network has just returned. */
    data object Reconnecting : WalletConnectionStatus

    /** A server is reached and the wallet has been behind for long enough to show its progress. */
    data object SyncRunning : WalletConnectionStatus

    /**
     * The wallet was up to date a moment ago and is scanning what arrived since, usually one block. Everything that
     * shows for an up-to-date wallet stays, so that nothing flickers on each block.
     */
    data object CatchingUp : WalletConnectionStatus

    /** A server is reached and the wallet is synced. */
    data object UpToDate : WalletConnectionStatus
}

/**
 * The one source of truth for the wallet's connection status: the Home message and the help sheet behind the
 * disconnected banner both read it. App-scoped, so its timers survive leaving Home and its state survives synchronizer
 * swaps.
 */
interface WalletConnectionStatusRepository {
    val status: StateFlow<WalletConnectionStatus>

    /** The [WalletConnectionStatus.Problem] of [status], or null while there is none. */
    val problem: StateFlow<ConnectionProblem?>

    fun init()
}

class WalletConnectionStatusRepositoryImpl(
    private val walletSnapshotDataSource: WalletSnapshotDataSource,
    private val networkConnectivityProvider: NetworkConnectivityProvider,
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
) : WalletConnectionStatusRepository {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    override val status = MutableStateFlow<WalletConnectionStatus>(WalletConnectionStatus.Pending)

    override val problem: StateFlow<ConnectionProblem?> =
        status
            .map { (it as? WalletConnectionStatus.Problem)?.problem }
            .stateIn(scope, SharingStarted.Eagerly, null)

    override fun init() {
        walletConnectionStatusFlow(
            snapshots = walletSnapshotDataSource.observe(),
            networkState = networkConnectivityProvider.observeNetworkState(),
            isTorEnabled = isTorEnabledStorageProvider.observe().map { it == true },
        ).onEach { next -> status.update { next } }
            .launchIn(scope)
    }
}

/**
 * The [WalletConnectionStatus] of a wallet, from its [snapshots], the device's [networkState] and whether Tor is on.
 * [timeSource] must run on the clock of the collecting dispatcher's delays.
 *
 * - Without a wallet (a null snapshot) nothing shows, no timer runs and everything remembered is dropped.
 * - [NetworkState.NONE] is [ConnectionProblem.OFFLINE] at once, whatever the synchronizer says.
 *   [NetworkState.UNCONFIRMED] is only after [UNCONFIRMED_NETWORK_GRACE], and only while no server is reached:
 *   Android's check can fail although the server answers.
 * - A server that is not reached while there is a network opens an [UnreachableEpisode], whose ladder is chosen when
 *   it opens and kept until a server is reached or the device goes offline. The server is never blamed while Android
 *   has not confirmed the network.
 * - A reached server with a wallet that is behind is [WalletConnectionStatus.SyncRunning] once the wallet has not been
 *   up to date for [SYNC_NOTICE_DELAY], time spent connecting included.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun walletConnectionStatusFlow(
    snapshots: Flow<WalletSnapshot?>,
    networkState: Flow<NetworkState>,
    isTorEnabled: Flow<Boolean>,
    timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
): Flow<WalletConnectionStatus> =
    combine(snapshots, networkState, isTorEnabled) { snapshot, network, isTorOn ->
        snapshot?.let {
            ConnectionInputs(
                isServerReached = it.isServerReached(),
                isSynced = it.status == Synchronizer.Status.SYNCED,
                isChainTipFresh = it.isChainTipFresh,
                networkState = network,
                isTorEnabled = isTorOn,
            )
        }
    }.distinctUntilChanged()
        .runningFold(null as ConnectionTimeline?) { previous, inputs ->
            inputs?.let { connectionTimelineOf(previous, it, timeSource.markNow()) }
        }.transformLatest { timeline ->
            do {
                val now = timeSource.markNow()
                emit(timeline?.statusAt(now) ?: WalletConnectionStatus.Pending)
                val untilNextStep = timeline?.untilNextStepAt(now)
                untilNextStep?.let { delay(it) }
            } while (untilNextStep != null)
        }.distinctUntilChanged()

/**
 * Whether the snapshot shows a server reached: a running synchronizer that has obtained the chain tip from a server
 * ([WalletSnapshot.isChainTipFresh]) and does not report itself disconnected.
 */
private fun WalletSnapshot.isServerReached(): Boolean =
    isChainTipFresh && (status == Synchronizer.Status.SYNCING || status == Synchronizer.Status.SYNCED)

private data class ConnectionInputs(
    val isServerReached: Boolean,
    val isSynced: Boolean,
    val isChainTipFresh: Boolean,
    val networkState: NetworkState,
    val isTorEnabled: Boolean,
)

/** One stretch of time in which there is a network but no server is reached: [ladder] climbed from [since]. */
private class UnreachableEpisode(
    val since: ComparableTimeMark,
    val ladder: List<LadderStep>,
)

/** The [status] an [UnreachableEpisode] reaches after [delay]. */
private class LadderStep(
    val delay: Duration,
    val status: WalletConnectionStatus,
)

private val SERVER_UNREACHABLE = WalletConnectionStatus.Problem(ConnectionProblem.SERVER_UNREACHABLE)

/** No server reached since the start: a launch, a new synchronizer, a resume after a long stop. */
private val CONNECT_LADDER =
    listOf(
        LadderStep(CONNECTING_MESSAGE_DELAY, WalletConnectionStatus.Connecting(isStillConnecting = false)),
        LadderStep(STILL_CONNECTING_MESSAGE_DELAY, WalletConnectionStatus.Connecting(isStillConnecting = true)),
        LadderStep(CONNECTING_SERVER_UNREACHABLE_DELAY, SERVER_UNREACHABLE),
    )

/** The server answered in this run and stopped. */
private val MID_SESSION_LADDER =
    listOf(
        LadderStep(RECONNECTING_MESSAGE_DELAY, WalletConnectionStatus.Reconnecting),
        LadderStep(RECONNECTING_SERVER_UNREACHABLE_DELAY, SERVER_UNREACHABLE),
    )

/** The network returned after the wallet read as offline. */
private fun networkBackLadder(isTorEnabled: Boolean) =
    listOf(
        LadderStep(ZERO, WalletConnectionStatus.Reconnecting),
        LadderStep(reconnectGraceFor(isTorEnabled), SERVER_UNREACHABLE),
    )

/** The latest [inputs] with the starts of everything that is being timed. */
private class ConnectionTimeline(
    val inputs: ConnectionInputs,
    /** Since when the network is [NetworkState.UNCONFIRMED] without interruption; null while it is not. */
    val unconfirmedSince: ComparableTimeMark?,
    val episode: UnreachableEpisode?,
    /** Since when the wallet is not up to date; null while it is. */
    val behindSince: ComparableTimeMark?,
    val isCatchingUp: Boolean,
) {
    val isUpToDate = behindSince == null

    fun isOfflineAt(now: ComparableTimeMark) = inputs.isOfflineAt(now, unconfirmedSince)

    fun statusAt(now: ComparableTimeMark): WalletConnectionStatus =
        when {
            isOfflineAt(now) -> WalletConnectionStatus.Problem(ConnectionProblem.OFFLINE)
            episode != null -> episode.statusAt(now)
            behindSince == null -> WalletConnectionStatus.UpToDate
            now - behindSince >= SYNC_NOTICE_DELAY -> WalletConnectionStatus.SyncRunning
            isCatchingUp -> WalletConnectionStatus.CatchingUp
            else -> WalletConnectionStatus.Pending
        }

    private fun UnreachableEpisode.statusAt(now: ComparableTimeMark): WalletConnectionStatus =
        ladder
            .lastOrNull { step ->
                val isBlamingServer = step.status == SERVER_UNREACHABLE
                now - since >= step.delay && !(isBlamingServer && inputs.networkState != NetworkState.ONLINE)
            }?.status ?: WalletConnectionStatus.Pending

    /** How long after [now] the next timed step comes; null when only new inputs can change the status. */
    fun untilNextStepAt(now: ComparableTimeMark): Duration? =
        buildList {
            unconfirmedSince?.let { add(it + UNCONFIRMED_NETWORK_GRACE) }
            episode?.let { episode -> episode.ladder.forEach { add(episode.since + it.delay) } }
            behindSince?.let { add(it + SYNC_NOTICE_DELAY) }
        }.map { it - now }
            .filter { it > ZERO }
            .minOrNull()
}

private fun ConnectionInputs.isOfflineAt(
    now: ComparableTimeMark,
    unconfirmedSince: ComparableTimeMark?
): Boolean =
    when (networkState) {
        NetworkState.NONE -> {
            true
        }

        NetworkState.UNCONFIRMED -> {
            !isServerReached && unconfirmedSince != null && now - unconfirmedSince >= UNCONFIRMED_NETWORK_GRACE
        }

        NetworkState.ONLINE -> {
            false
        }
    }

private fun connectionTimelineOf(
    previous: ConnectionTimeline?,
    inputs: ConnectionInputs,
    now: ComparableTimeMark,
): ConnectionTimeline {
    val unconfirmedSince =
        if (inputs.networkState == NetworkState.UNCONFIRMED) previous?.unconfirmedSince ?: now else null
    val isOffline = inputs.isOfflineAt(now, unconfirmedSince)
    val isReached = inputs.isServerReached && !isOffline
    val isUpToDate = isReached && inputs.isSynced
    return ConnectionTimeline(
        inputs = inputs,
        unconfirmedSince = unconfirmedSince,
        episode = if (isOffline || isReached) null else unreachableEpisodeOf(previous, inputs, now),
        behindSince = if (isUpToDate) null else previous?.behindSince ?: now,
        isCatchingUp = isReached && !isUpToDate && (previous?.isUpToDate == true || previous?.isCatchingUp == true),
    )
}

/** The episode that is already running, or a new one with the ladder that fits how the server was lost. */
private fun unreachableEpisodeOf(
    previous: ConnectionTimeline?,
    inputs: ConnectionInputs,
    now: ComparableTimeMark,
): UnreachableEpisode =
    when {
        previous?.isOfflineAt(now) == true -> UnreachableEpisode(now, networkBackLadder(inputs.isTorEnabled))
        previous?.episode != null -> previous.episode
        inputs.isChainTipFresh -> UnreachableEpisode(now, MID_SESSION_LADDER)
        else -> UnreachableEpisode(now, CONNECT_LADDER)
    }
