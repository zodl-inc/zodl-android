package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.Synchronizer
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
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
 * swaps. The timers run only while the app is in the foreground; in the background the status keeps its last value.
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
    private val applicationStateProvider: ApplicationStateProvider,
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
            isInForeground = applicationStateProvider.isInForeground,
        ).onEach { next -> status.update { next } }
            .launchIn(scope)
    }
}

/**
 * The [WalletConnectionStatus] of a wallet, from its [snapshots], the device's [networkState], whether Tor is on and
 * whether the app is in the foreground.
 * [timeSource] must run on the clock of the collecting dispatcher's delays.
 *
 * - Without a wallet (a null snapshot) nothing shows, no timer runs and everything remembered is dropped.
 * - [NetworkState.NONE] is [ConnectionProblem.OFFLINE] at once, whatever the synchronizer says.
 *   [NetworkState.UNCONFIRMED] is only once no server has been reached over it for [UNCONFIRMED_NETWORK_GRACE]:
 *   Android's check can fail although the server answers. A connect over Tor also waits
 *   at least [CONNECTING_SERVER_UNREACHABLE_DELAY_WITH_TOR] from its start.
 * - A server that is not reached while there is a network opens an [UnreachableEpisode], whose ladder is chosen when
 *   it opens and kept until a server is reached or the device goes offline. The server is never blamed while Android
 *   has not confirmed the network.
 * - A connect over Tor blames the server only after [CONNECTING_SERVER_UNREACHABLE_DELAY_WITH_TOR]. Tor turning on
 *   during a connect, which is also how a setting that is read late arrives, moves the connect to that time, counted
 *   from its start. Tor turning off leaves a running connect as it is.
 * - For [reconnectGraceFor] after the network returned to a wallet that read as offline, a server that is not reached
 *   is [WalletConnectionStatus.Reconnecting] at once and is blamed only when that grace, counted from the return, is
 *   over. This holds also when the synchronizer still says synced or syncing at the return and reports the loss
 *   seconds later; until it does, its status shows as usual.
 * - A reached server with a wallet that is behind is [WalletConnectionStatus.SyncRunning] once the wallet has not been
 *   up to date for [SYNC_NOTICE_DELAY], time spent connecting included.
 * - In the background the synchronizer is stopped, so no timer advances and the status keeps its last value. On the
 *   return a server that is not reached opens a new episode, and so a reconnect grace that was running starts again.
 *   With a stale chain tip it is a new connect instead, unless the wallet was left offline. The snapshot is still the
 *   one from before the stop at that moment, so a tip that turns stale only once the synchronizer runs again also makes
 *   it a new connect, counted from the return. The other timers go on where they stopped.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun walletConnectionStatusFlow(
    snapshots: Flow<WalletSnapshot?>,
    networkState: Flow<NetworkState>,
    isTorEnabled: Flow<Boolean>,
    isInForeground: Flow<Boolean>,
    timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
): Flow<WalletConnectionStatus> =
    combine(snapshots, networkState, isTorEnabled, isInForeground) { snapshot, network, isTorOn, isForeground ->
        snapshot?.let {
            ConnectionInputs(
                isServerReached = it.isServerReached(),
                isNewSynchronizer = it.status == Synchronizer.Status.INITIALIZING,
                isSynced = it.status == Synchronizer.Status.SYNCED,
                isChainTipFresh = it.isChainTipFresh,
                networkState = network,
                isTorEnabled = isTorOn,
                isInForeground = isForeground,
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
    val isNewSynchronizer: Boolean,
    val isSynced: Boolean,
    val isChainTipFresh: Boolean,
    val networkState: NetworkState,
    val isTorEnabled: Boolean,
    val isInForeground: Boolean,
) {
    val isUnconfirmedAndUnreached = networkState == NetworkState.UNCONFIRMED && !isServerReached

    /** Whether there is a network over which no server is reached, which is what an [UnreachableEpisode] times. */
    val isUnreachedOverNetwork = networkState != NetworkState.NONE && !isServerReached

    /** Whether there is no network, or an unconfirmed one has lasted until [offlineFrom]. */
    fun isOfflineAt(
        now: ComparableTimeMark,
        offlineFrom: ComparableTimeMark?
    ) = networkState == NetworkState.NONE || (offlineFrom != null && now >= offlineFrom)

    /** Whether only the network, Tor or the foreground differ from [other], and not the synchronizer's own state. */
    fun hasSameSnapshotAs(other: ConnectionInputs) =
        this == other.copy(networkState = networkState, isTorEnabled = isTorEnabled, isInForeground = isInForeground)
}

/** One stretch of time in which there is a network but no server is reached: [ladder] climbed from [since]. */
private class UnreachableEpisode(
    val since: ComparableTimeMark,
    val ladder: List<LadderStep>,
) {
    val isConnectOverTor = ladder === CONNECT_LADDER_WITH_TOR

    fun shiftedBy(duration: Duration) = UnreachableEpisode(since + duration, ladder)

    /** The same episode with the times for Tor when it is a connect and Tor is on now. */
    fun withTorTimes(isTorEnabled: Boolean) =
        if (isTorEnabled && ladder === CONNECT_LADDER) UnreachableEpisode(since, CONNECT_LADDER_WITH_TOR) else this

    /** Whether the ladder still has a step to climb at [now]. */
    fun isClimbingAt(now: ComparableTimeMark) = now - since < ladder.last().delay
}

/** The [status] an [UnreachableEpisode] reaches after [delay]. */
private class LadderStep(
    val delay: Duration,
    val status: WalletConnectionStatus,
)

/** The app has been in the background since [since], when [status] was showing. */
private class BackgroundPause(
    val since: ComparableTimeMark,
    val status: WalletConnectionStatus,
)

private val OFFLINE = WalletConnectionStatus.Problem(ConnectionProblem.OFFLINE)

private val SERVER_UNREACHABLE = WalletConnectionStatus.Problem(ConnectionProblem.SERVER_UNREACHABLE)

/** No server reached since the start: a launch, a new synchronizer, a resume after a long stop. */
private val CONNECT_LADDER = connectLadder(isTorEnabled = false)

private val CONNECT_LADDER_WITH_TOR = connectLadder(isTorEnabled = true)

private fun connectLadder(isTorEnabled: Boolean) =
    listOf(
        LadderStep(CONNECTING_MESSAGE_DELAY, WalletConnectionStatus.Connecting(isStillConnecting = false)),
        LadderStep(STILL_CONNECTING_MESSAGE_DELAY, WalletConnectionStatus.Connecting(isStillConnecting = true)),
        LadderStep(connectingServerUnreachableDelayFor(isTorEnabled), SERVER_UNREACHABLE),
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
private data class ConnectionTimeline(
    val inputs: ConnectionInputs,
    /** Since when the network is [NetworkState.UNCONFIRMED] and no server is reached; null while that is not so. */
    val unconfirmedSince: ComparableTimeMark?,
    /** Runs on while an unconfirmed network reads as offline, so that its times are not taken for new ones. */
    val episode: UnreachableEpisode?,
    /** The episode of any server loss that begins within the grace after the network returned; null outside it. */
    val networkBack: UnreachableEpisode?,
    /** Since when the wallet is not up to date; null while it is. */
    val behindSince: ComparableTimeMark?,
    val isCatchingUp: Boolean,
    /** Set while the app is in the background. */
    val pause: BackgroundPause?,
    /**
     * When the app returned to the foreground, while what was decided then still rests on the chain tip from before the
     * stop; see [provisionalResumeOf].
     */
    val provisionalResume: ComparableTimeMark?,
) {
    val isUpToDateOrCatchingUp = behindSince == null || isCatchingUp

    private val offlineFrom = offlineFrom(unconfirmedSince, episode)

    fun isOfflineAt(now: ComparableTimeMark) = inputs.isOfflineAt(now, offlineFrom)

    fun shiftedBy(duration: Duration) =
        copy(
            unconfirmedSince = unconfirmedSince?.plus(duration),
            episode = episode?.shiftedBy(duration),
            networkBack = networkBack?.shiftedBy(duration),
            behindSince = behindSince?.plus(duration),
        )

    /**
     * This timeline with what a return to the foreground decided corrected, when [next] is the first to show that the
     * chain tip went stale during the stop: a new connect, counted from the return. The tip of a new synchronizer says
     * nothing about the stop.
     */
    fun correctedBy(
        next: ConnectionInputs,
        now: ComparableTimeMark
    ): ConnectionTimeline {
        val isCorrection = !next.isChainTipFresh && !next.isNewSynchronizer && !isOfflineAt(now)
        return if (provisionalResume != null && isCorrection) {
            copy(episode = UnreachableEpisode(provisionalResume, CONNECT_LADDER), networkBack = null)
        } else {
            this
        }
    }

    fun statusAt(now: ComparableTimeMark): WalletConnectionStatus =
        when {
            pause != null -> pause.status
            isOfflineAt(now) -> OFFLINE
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
        stepMarks()
            .map { it - now }
            .filter { it > ZERO }
            .minOrNull()
            .takeIf { pause == null }

    private fun stepMarks(): List<ComparableTimeMark> =
        buildList {
            offlineFrom?.let { add(it) }
            episode?.let { episode -> episode.ladder.forEach { add(episode.since + it.delay) } }
            behindSince?.let { add(it + SYNC_NOTICE_DELAY) }
        }
}

/**
 * From when a wallet that has reached no server since [unconfirmedSince] over an unconfirmed network reads as offline;
 * null while the network is not the question. That is [UNCONFIRMED_NETWORK_GRACE] later, but for a connect over Tor
 * ([episode]) not before its server would be blamed.
 */
private fun offlineFrom(
    unconfirmedSince: ComparableTimeMark?,
    episode: UnreachableEpisode?,
): ComparableTimeMark? =
    unconfirmedSince?.let {
        val graceEnd = it + UNCONFIRMED_NETWORK_GRACE
        if (episode?.isConnectOverTor == true) {
            maxOf(graceEnd, episode.since + CONNECTING_SERVER_UNREACHABLE_DELAY_WITH_TOR)
        } else {
            graceEnd
        }
    }

/**
 * The timeline after [inputs] arrived. In the background it follows the inputs on a clock that stands still at the
 * moment the app left; on the return every mark moves by the time spent away, so only foreground time counts.
 */
private fun connectionTimelineOf(
    previous: ConnectionTimeline?,
    inputs: ConnectionInputs,
    now: ComparableTimeMark,
): ConnectionTimeline {
    val pause = previous?.pause
    return when {
        !inputs.isInForeground -> {
            val newPause = pause ?: BackgroundPause(now, previous?.statusAt(now) ?: WalletConnectionStatus.Pending)
            nextTimelineOf(previous, inputs, newPause.since, pause = newPause)
        }

        pause != null -> {
            nextTimelineOf(previous.shiftedBy(now - pause.since), inputs, now, resumedFrom = pause)
        }

        else -> {
            nextTimelineOf(previous?.correctedBy(inputs, now), inputs, now)
        }
    }
}

private fun nextTimelineOf(
    previous: ConnectionTimeline?,
    inputs: ConnectionInputs,
    now: ComparableTimeMark,
    pause: BackgroundPause? = null,
    resumedFrom: BackgroundPause? = null,
): ConnectionTimeline {
    val unconfirmedSince = if (inputs.isUnconfirmedAndUnreached) previous?.unconfirmedSince ?: now else null
    val networkBack =
        if (pause != null) previous?.networkBack else networkBackEpisodeOf(previous, inputs, now, resumedFrom)
    val episode =
        if (inputs.isUnreachedOverNetwork) {
            networkBack ?: ordinaryEpisodeOf(previous?.takeIf { resumedFrom == null }, inputs, now)
        } else {
            null
        }
    val isOffline = inputs.isOfflineAt(now, offlineFrom(unconfirmedSince, episode))
    val isReached = inputs.isServerReached && !isOffline
    val isUpToDate = isReached && inputs.isSynced
    return ConnectionTimeline(
        inputs = inputs,
        unconfirmedSince = unconfirmedSince,
        episode = episode,
        networkBack = networkBack.takeIf { pause != null || !isOffline },
        behindSince = if (isUpToDate) null else previous?.behindSince ?: now,
        isCatchingUp = isReached && !isUpToDate && previous?.isUpToDateOrCatchingUp == true,
        pause = pause,
        provisionalResume =
            provisionalResumeOf(previous, inputs, now, resumedFrom).takeIf { pause == null && !isOffline },
    )
}

/**
 * Since when the decisions of a return to the foreground are provisional: the snapshot stays the one from before the
 * stop until the restarted synchronizer publishes, and only then can the chain tip turn out to be stale. It ends with
 * - the tip going stale, which [ConnectionTimeline.correctedBy] acts on;
 * - a snapshot that differs from the one at the return and has the server reached with a fresh tip. The unchanged
 *   snapshot reading as reached proves nothing, whatever the network does meanwhile. The synchronizer publishes the tip
 *   before its status and [WalletSnapshotDataSource.observe] never pairs a status with an older tip, so a changed
 *   status comes with the current tip;
 * - the wallet reading as offline, after which the network's return decides.
 *
 * A wallet that was left offline reconnects either way, so nothing is provisional then.
 */
private fun provisionalResumeOf(
    previous: ConnectionTimeline?,
    inputs: ConnectionInputs,
    now: ComparableTimeMark,
    resumedFrom: BackgroundPause?,
): ComparableTimeMark? =
    when {
        !inputs.isChainTipFresh -> null
        resumedFrom != null -> now.takeIf { resumedFrom.status != OFFLINE }
        previous == null || previous.isOfflineAt(now) -> null
        inputs.isServerReached && !inputs.hasSameSnapshotAs(previous.inputs) -> null
        else -> previous.provisionalResume
    }

/**
 * The episode that runs from the network's return, for a wallet that is not offline: a new one when it was offline
 * until now, otherwise the previous one while its grace lasts. A return to the foreground ([resumedFrom]) starts a
 * running grace again, because the synchronizer makes a new attempt then, and drops it once the chain tip is stale.
 */
private fun networkBackEpisodeOf(
    previous: ConnectionTimeline?,
    inputs: ConnectionInputs,
    now: ComparableTimeMark,
    resumedFrom: BackgroundPause?,
): UnreachableEpisode? {
    val running = previous?.networkBack?.takeIf { it.isClimbingAt(now) }
    val isStarting =
        if (resumedFrom != null) {
            resumedFrom.status == OFFLINE || (running != null && inputs.isChainTipFresh)
        } else {
            previous?.isOfflineAt(now) == true && previous.inputs.networkState != inputs.networkState
        }
    return when {
        isStarting -> UnreachableEpisode(now, networkBackLadder(inputs.isTorEnabled))
        resumedFrom != null -> null
        else -> running
    }
}

/** A server loss that no returned network explains: the running one, or one by whether the server had answered. */
private fun ordinaryEpisodeOf(
    previous: ConnectionTimeline?,
    inputs: ConnectionInputs,
    now: ComparableTimeMark,
): UnreachableEpisode {
    val episode =
        previous?.episode
            ?: UnreachableEpisode(now, if (inputs.isChainTipFresh) MID_SESSION_LADDER else CONNECT_LADDER)
    return episode.withTorTimes(inputs.isTorEnabled)
}
