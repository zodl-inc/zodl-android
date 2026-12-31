package co.electriccoin.zcash.ui.common.repository

import androidx.annotation.VisibleForTesting
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.NetworkConnectivityProvider
import co.electriccoin.zcash.ui.common.provider.NetworkState
import co.electriccoin.zcash.ui.common.provider.TorConnectionProbe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * Whether Tor itself is what keeps the wallet from its server. Neither the synchronizer nor the private connection can
 * tell a blocked Tor from a server that does not answer, so while Tor is on and the phone is online, a connection that
 * takes too long and a private connection outage are both checked with [TorConnectionProbe].
 */
interface TorFailureRepository {
    /**
     * [TorCheckState.FAILING] lasts until a probe gets through, Tor is turned off, the phone is not online or [retry].
     * A connection status or a private connection outage that recovers does not end it, it only starts a probe at once.
     */
    val state: Flow<TorCheckState>

    /**
     * Not null while the user is to be told about [TorCheckState.FAILING], which ends with [onPromptDismissed]. The
     * value changes when the prompt is to be shown anew, because the UI it was shown in is gone. It stays null for a
     * start of Tor that the user has already closed the sheet about.
     */
    val prompt: Flow<Int?>

    /**
     * True while [AutomaticServerRepository.ohttpUnavailable] is and Tor is known not to be its cause, so whoever
     * blames the private connection waits for this. An outage recorded before Tor was found to work may still be Tor's,
     * so it is confirmed only after the relay itself has failed to answer twice since then. An outage that began with
     * Tor off, and one whose Tor check ended without a verdict, are confirmed at once.
     */
    val isOhttpOutageConfirmed: Flow<Boolean>

    fun init()

    /** Drops the confirmed failure and checks Tor again, also when the connection status does not change. */
    fun retry()

    /**
     * The user has closed the sheet. With [isTorStarting] it was about a Tor that is still starting, so a failure of
     * that start is not told again. The start is over once a server is reached or Tor works, when the phone goes
     * offline, the app goes to the background or Tor is turned off, and with [retry] and [onAppStarted].
     */
    fun onPromptDismissed(isTorStarting: Boolean)

    /** The UI was started without a saved state, so a sheet that was open is lost and a dismissal is over. */
    fun onAppStarted()
}

enum class TorCheckState {
    /** Nothing points at Tor, or it was checked and works. */
    IDLE,

    /** Tor may be failing and there is no verdict yet. */
    CHECKING,

    /** Tor is confirmed to be what fails. */
    FAILING,
}

class TorFailureRepositoryImpl(
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
    private val networkConnectivityProvider: NetworkConnectivityProvider,
    private val walletConnectionStatusRepository: WalletConnectionStatusRepository,
    private val automaticServerRepository: AutomaticServerRepository,
    private val applicationStateProvider: ApplicationStateProvider,
    private val torConnectionProbe: TorConnectionProbe,
) : TorFailureRepository {
    @VisibleForTesting
    internal var scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private val check = MutableStateFlow(TorCheck())

    override val state: Flow<TorCheckState> = check.map { it.state }.distinctUntilChanged()

    override val prompt: Flow<Int?> = check.map { it.prompt }.distinctUntilChanged()

    override val isOhttpOutageConfirmed: Flow<Boolean> = check.map { it.isOhttpOutageChecked }.distinctUntilChanged()

    override fun init() {
        scope.launch {
            combine(
                isTorEnabledStorageProvider.observe(),
                networkConnectivityProvider.observeNetworkState(),
                walletConnectionStatusRepository.status,
                ohttpUnavailable(),
                applicationStateProvider.isInForeground,
            ) { isTorEnabled, networkState, status, isOhttpUnavailable, isInForeground ->
                TorCheckInputs(
                    isTorEnabled = isTorEnabled == true,
                    isOnline = networkState == NetworkState.ONLINE,
                    status = status,
                    isOhttpUnavailable = isOhttpUnavailable,
                    isInForeground = isInForeground,
                )
            }.collect { inputs -> check.update { it.follow(inputs) } }
        }
        scope.launch { probeWhileNeeded() }
    }

    override fun retry() = check.update { it.restarted() }

    override fun onPromptDismissed(isTorStarting: Boolean) = check.update { it.dismissed(isTorStarting) }

    override fun onAppStarted() =
        check.update { it.copy(uiSession = it.uiSession + 1, isDismissed = false, isStartDismissed = false) }

    /** The status must be followed even when this signal has no value yet or fails. */
    private fun ohttpUnavailable(): Flow<Boolean> =
        automaticServerRepository.ohttpUnavailable
            .onStart { emit(false) }
            .catch {
                Twig.error(it) { "Tor check: the private connection signal failed" }
                emit(false)
            }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun probeWhileNeeded() =
        check
            .map { it.run }
            .distinctUntilChanged()
            .collectLatest { run ->
                when (run?.state) {
                    TorCheckState.CHECKING -> probeForVerdict(run)
                    TorCheckState.FAILING -> probeForRecovery(run)
                    TorCheckState.IDLE -> recheckOutage(run)
                    null -> Unit
                }
            }

    /** Probes on until the result can be published, so that what gets published is never older than one probe. */
    private suspend fun probeForVerdict(run: TorCheckRun) {
        withTimeoutOrNull(CHECK_TIMEOUT) {
            while (true) {
                probe(run)
                delay(PROBE_PAUSE)
            }
        }
        check.update { it.expired(run) }
    }

    /** The first run follows the probe that confirmed the failure, the others have a reason to probe at once. */
    private suspend fun probeForRecovery(run: TorCheckRun) {
        if (run.recheck == 0) delay(RECHECK_PAUSE)
        while (true) {
            withTimeoutOrNull(CHECK_TIMEOUT) { probe(run) }
            delay(RECHECK_PAUSE)
        }
    }

    /** Asks the relay on until the outage is confirmed or clears: a relay that answers now can fail again. */
    private suspend fun recheckOutage(run: TorCheckRun) {
        while (true) {
            val isOutage = automaticServerRepository.recheckOhttpOutage()
            check.update { it.outageRechecked(run, isOutage) }
            delay(if (isOutage == false) RECHECK_PAUSE else PROBE_PAUSE)
        }
    }

    private suspend fun probe(run: TorCheckRun) {
        val result = torConnectionProbe.probe()
        check.update { it.completed(run, result) }
    }
}

private data class TorCheckInputs(
    val isTorEnabled: Boolean,
    val isOnline: Boolean,
    val status: WalletConnectionStatus,
    val isOhttpUnavailable: Boolean,
    val isInForeground: Boolean,
) {
    val isTorSuspect = isTorEnabled && isOnline && (status.isTakingTooLong() || isOhttpUnavailable)

    /** Whether the user can be told: before that the connection may still succeed. */
    val canPublish = status == SERVER_UNREACHABLE || isOhttpUnavailable

    val isServerReached = status.isServerReached() && !isOhttpUnavailable

    val canTorBeStarting = isTorEnabled && isOnline && isInForeground && !status.isServerReached()
}

/**
 * What is to be probed now: Tor, or in [TorCheckState.IDLE] the relay. A new value cancels the probe of the previous
 * one, whose result is then dropped.
 */
private data class TorCheckRun(
    val id: Int,
    val state: TorCheckState,
    val recheck: Int,
)

/** One value for everything the check decides from, so that no reader sees a new outage with an old verdict. */
@Suppress("TooManyFunctions")
private data class TorCheck(
    val inputs: TorCheckInputs? = null,
    val state: TorCheckState = TorCheckState.IDLE,
    /** Counts the checks. */
    val id: Int = 0,
    /** Counts the reasons to probe again at once. */
    val recheck: Int = 0,
    /** The last result of this check, kept until it can be published. */
    val result: TorConnectionProbe.Result? = null,
    val isOhttpOutageChecked: Boolean = false,
    /** Tor works, but the outage was recorded before that: the relay is to be asked whether it still stands. */
    val isOutageRecheckDue: Boolean = false,
    /** How many times in a row the relay did not answer since Tor works. */
    val failedOutageRechecks: Int = 0,
    /** Counts the starts of the UI. */
    val uiSession: Int = 0,
    val isDismissed: Boolean = false,
    /** The user has closed the sheet about the start of Tor that still goes on. */
    val isStartDismissed: Boolean = false,
) {
    /** Nothing is probed in the background. */
    val run =
        TorCheckRun(id, state, recheck)
            .takeIf { inputs?.isInForeground == true && (state != TorCheckState.IDLE || canRecheckOutage(inputs)) }

    val prompt = uiSession.takeIf { state == TorCheckState.FAILING && !isDismissed }

    fun follow(next: TorCheckInputs): TorCheck {
        val isNewOutage = isNewOutage(next)
        val followed =
            copy(
                inputs = next,
                result = result.takeIf { next.isInForeground },
                isOhttpOutageChecked =
                    next.isOhttpUnavailable && (isOhttpOutageChecked || (isNewOutage && !next.isTorEnabled)),
                isOutageRecheckDue = isOutageRecheckDue && next.isOhttpUnavailable,
                isStartDismissed = isStartDismissed && next.canTorBeStarting,
            ).outageRecheckRestarted(inputs)
        return when {
            state == TorCheckState.FAILING && next.isTorEnabled && next.isOnline -> followed.rechecked(inputs)
            !next.isTorSuspect -> followed.copy(state = TorCheckState.IDLE)
            state != TorCheckState.CHECKING && isNewReason(next) -> followed.started()
            else -> followed.published()
        }
    }

    private fun isNewOutage(next: TorCheckInputs) = next.isOhttpUnavailable && inputs?.isOhttpUnavailable != true

    private fun isNewReason(next: TorCheckInputs) =
        inputs?.isTorSuspect != true || isNewOutage(next) || (next.canPublish && !inputs.canPublish)

    fun restarted() =
        (if (inputs?.isTorSuspect == true) started() else copy(state = TorCheckState.IDLE))
            .copy(isStartDismissed = false)

    fun dismissed(isTorStarting: Boolean) =
        copy(
            isDismissed = state == TorCheckState.FAILING,
            isStartDismissed = isTorStarting && state != TorCheckState.FAILING,
        )

    fun completed(
        run: TorCheckRun,
        result: TorConnectionProbe.Result
    ) = when {
        run != this.run -> this

        result == TorConnectionProbe.Result.WORKS &&
            (state == TorCheckState.FAILING || inputs?.canPublish == true) -> recovered()

        result == TorConnectionProbe.Result.WORKS -> copy(result = result, isStartDismissed = false)

        else -> copy(result = result).published()
    }

    /** Without any verdict Tor is not blamed, and nothing waits for one any longer. */
    fun expired(run: TorCheckRun) = if (run == this.run) cleared() else this

    fun outageRechecked(
        run: TorCheckRun,
        isOutage: Boolean?
    ): TorCheck {
        val failures = if (isOutage == true) failedOutageRechecks + 1 else 0
        return when {
            run != this.run -> this
            failures < OUTAGE_CONFIRMATIONS -> copy(failedOutageRechecks = failures)
            else -> copy(isOhttpOutageChecked = true, isOutageRecheckDue = false, failedOutageRechecks = 0)
        }
    }

    private fun canRecheckOutage(inputs: TorCheckInputs) = isOutageRecheckDue && inputs.isOnline

    /** What the relay did before the app left, before the phone was offline or over another route says nothing now. */
    private fun outageRecheckRestarted(previous: TorCheckInputs?): TorCheck {
        val isInterrupted = inputs?.isInForeground != true || !inputs.isOnline
        val isRouteChanged = inputs?.isTorEnabled != previous?.isTorEnabled
        return if (isOutageRecheckDue && (isInterrupted || isRouteChanged)) {
            copy(recheck = recheck + 1, failedOutageRechecks = 0)
        } else {
            this
        }
    }

    /** The user is back or a server was reached: Tor may work again. */
    private fun rechecked(previous: TorCheckInputs?): TorCheck {
        val isBack = inputs?.isInForeground == true && previous?.isInForeground != true
        val isReached = inputs?.isServerReached == true && previous?.isServerReached != true
        return if (isBack || isReached) copy(recheck = recheck + 1) else this
    }

    private fun started() =
        copy(
            state = TorCheckState.CHECKING,
            id = id + 1,
            recheck = 0,
            result = null,
            isOhttpOutageChecked = false,
            isOutageRecheckDue = false,
            failedOutageRechecks = 0,
            isDismissed = false,
        )

    private fun cleared() =
        copy(state = TorCheckState.IDLE, isOhttpOutageChecked = inputs?.isOhttpUnavailable == true)

    /** Tor works. An outage that is still flagged can be one that Tor caused while it did not. */
    private fun recovered() =
        copy(
            state = TorCheckState.IDLE,
            isOutageRecheckDue = inputs?.isOhttpUnavailable == true,
            failedOutageRechecks = 0,
            isStartDismissed = false,
        )

    private fun published() =
        if (state == TorCheckState.CHECKING &&
            result == TorConnectionProbe.Result.FAILS &&
            inputs?.canPublish == true
        ) {
            copy(state = TorCheckState.FAILING, isDismissed = isStartDismissed)
        } else {
            this
        }
}

private val SERVER_UNREACHABLE = WalletConnectionStatus.Problem(ConnectionProblem.SERVER_UNREACHABLE)

private fun WalletConnectionStatus.isTakingTooLong() =
    when (this) {
        is WalletConnectionStatus.Connecting -> isStillConnecting
        is WalletConnectionStatus.Problem -> problem == ConnectionProblem.SERVER_UNREACHABLE
        WalletConnectionStatus.Reconnecting -> true
        else -> false
    }

private fun WalletConnectionStatus.isServerReached() =
    this == WalletConnectionStatus.SyncRunning ||
        this == WalletConnectionStatus.CatchingUp ||
        this == WalletConnectionStatus.UpToDate

private val PROBE_PAUSE = 5.seconds

private val RECHECK_PAUSE = 60.seconds

/** How many times in a row the relay must not answer before the outage is confirmed. */
private const val OUTAGE_CONFIRMATIONS = 2

/** How long the SDK tries to start Tor, for one caller at a time. */
private val TOR_BOOTSTRAP_TIMEOUT = 60.seconds

/** How long a request over a blocked Tor takes to fail. */
private val TOR_REQUEST_TIMEOUT = 30.seconds

/**
 * How long a check may go on without a verdict, which also bounds how long a private connection outage waits for one;
 * a Tor that works is followed by the recheck of the outage. A probe must fit in even when it first waits for a failing
 * start of Tor by another caller.
 */
private val CHECK_TIMEOUT = TOR_BOOTSTRAP_TIMEOUT * 2 + TOR_REQUEST_TIMEOUT + 10.seconds
