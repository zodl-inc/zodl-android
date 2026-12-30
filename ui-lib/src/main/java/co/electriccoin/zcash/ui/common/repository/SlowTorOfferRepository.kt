package co.electriccoin.zcash.ui.common.repository

import androidx.annotation.VisibleForTesting
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.NetworkConnectivityProvider
import co.electriccoin.zcash.ui.common.provider.NetworkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

/** Whether to offer to turn Tor off, because the sync over it makes almost no progress. */
interface SlowTorOfferRepository {
    /** The offer is due and nothing in the wallet's connection holds it back. */
    val isReadyToShow: Flow<Boolean>

    /** The offer is on the screen, from [onPresented] until it is answered, closed or over by itself. */
    val isOffered: Flow<Boolean>

    /** No server has been reached over Tor yet, and Tor is not known to fail. */
    val isTorStarting: Boolean

    fun init()

    /** The offer is about to be shown. False when it is no longer ready, and it must not be shown then. */
    fun onPresented(): Boolean

    /** The offer is gone without an answer, so the time counts anew. Does nothing without an open offer. */
    fun onClosed()

    /** The user has closed the sheet: nothing is offered again until [startOver] or until Tor is turned off. */
    fun onAnswered()

    /** Forgets the open offer, what was counted and that the user has closed the sheet. The time counts anew. */
    fun startOver()
}

class SlowTorOfferRepositoryImpl(
    private val walletSnapshotDataSource: WalletSnapshotDataSource,
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
    private val networkConnectivityProvider: NetworkConnectivityProvider,
    private val applicationStateProvider: ApplicationStateProvider,
    private val torFailureRepository: TorFailureRepository,
    private val automaticServerRepository: AutomaticServerRepository,
    private val transactionRepository: TransactionRepository,
) : SlowTorOfferRepository {
    @VisibleForTesting
    internal var scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    /** Must run on the clock of the delays in [scope]. */
    @VisibleForTesting
    internal var timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic

    private val offer = MutableStateFlow(SlowTorOffer())

    override val isReadyToShow: Flow<Boolean> = offer.map { it.isReadyToShow }.distinctUntilChanged()

    override val isOffered: Flow<Boolean> = offer.map { it.phase == SlowTorPhase.OFFERED }.distinctUntilChanged()

    override val isTorStarting: Boolean get() = offer.value.conditions.work == SlowTorWork.Connecting

    override fun init() {
        scope.launch { followConditions() }
        scope.launch { followTransactions() }
        scope.launch { finishCounts() }
    }

    override fun onPresented(): Boolean {
        val before = offer.getAndUpdate { it.presented() }
        if (before.isReadyToShow) {
            Twig.info { "Slow Tor: offered to turn it off, ${before.reason}, gained ${before.gainedPermille} permille" }
        }
        return before.isReadyToShow
    }

    override fun onClosed() = offer.update { it.closed(timeSource.markNow()) }

    override fun onAnswered() = offer.update { it.answered() }

    override fun startOver() = offer.update { it.newSession(timeSource.markNow()) }

    /**
     * The relay is asked over Tor too, so it goes silent while Tor is still starting. During a connect the private
     * connection is therefore down only once Tor is known not to be the cause.
     */
    private suspend fun followConditions() {
        val wallet =
            combine(
                walletSnapshotDataSource.observe(),
                isTorEnabledStorageProvider.observe(),
                torFailureRepository.state,
            ) { snapshot, isTorEnabled, torCheckState ->
                SlowTorConditions(
                    isTorInUse = snapshot != null && isTorEnabled == true,
                    work = slowTorWorkOf(snapshot, isTorEnabled == true, torCheckState),
                )
            }
        combine(
            wallet,
            networkConnectivityProvider.observeNetworkState(),
            applicationStateProvider.isInForeground,
            ohttpUnavailable(),
            torFailureRepository.isOhttpOutageConfirmed,
        ) { conditions, networkState, isInForeground, isOhttpUnavailable, isOhttpOutageConfirmed ->
            conditions.copy(
                isOnline = networkState == NetworkState.ONLINE,
                isInForeground = isInForeground,
                isPrivateConnectionDown =
                    if (conditions.work == SlowTorWork.Connecting) isOhttpOutageConfirmed else isOhttpUnavailable,
            )
        }.collect { conditions ->
            offer.update {
                it.follow(
                    next = conditions.copy(transactionsRevision = it.conditions.transactionsRevision),
                    now = timeSource.markNow()
                )
            }
        }
    }

    /** The wallet must be followed even when this signal has no value yet or fails. */
    private fun ohttpUnavailable(): Flow<Boolean> =
        automaticServerRepository.ohttpUnavailable
            .onStart { emit(false) }
            .catch {
                Twig.error(it) { "Slow Tor: the private connection signal failed" }
                emit(false)
            }

    /** Follows the list only while it matters, so that its queries do not run for nothing. */
    private suspend fun followTransactions() =
        offer
            .map { it.isFollowingTransactions }
            .distinctUntilChanged()
            .collectLatest { isFollowing ->
                if (isFollowing) {
                    transactionRepository.transactions
                        .filterNotNull()
                        .distinctUntilChanged()
                        .drop(1)
                        .collect { onTransactionsChanged() }
                }
            }

    private fun onTransactionsChanged() =
        offer.update {
            it.follow(
                next = it.conditions.copy(transactionsRevision = it.conditions.transactionsRevision + 1),
                now = timeSource.markNow()
            )
        }

    private suspend fun finishCounts() =
        offer
            .map { it.deadline }
            .distinctUntilChanged()
            .collectLatest { deadline ->
                if (deadline != null) {
                    delay(deadline - timeSource.markNow())
                    offer.update { it.timePassed(deadline) }
                }
            }
}
