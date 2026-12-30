package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.Synchronizer
import co.electriccoin.zcash.ui.common.model.SynchronizerError
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import kotlin.math.roundToInt
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.Duration.Companion.seconds

/** What the wallet waits for Tor with. */
internal sealed interface SlowTorWork {
    /** Nothing waits for Tor: it is off or fails, or the wallet is missing, failed to set up or is synced. */
    data object None : SlowTorWork

    /** No server has given a chain tip in this run yet, which stands for a Tor that is starting. */
    data object Connecting : SlowTorWork

    /** The sync runs over Tor. [permille] is its progress in tenths of a percent. */
    data class Syncing(
        val permille: Int
    ) : SlowTorWork

    /** The server was reached before, and right now Tor carries no sync. */
    data object Waiting : SlowTorWork
}

internal fun slowTorWorkOf(
    snapshot: WalletSnapshot?,
    isTorEnabled: Boolean,
    torCheckState: TorCheckState
): SlowTorWork =
    when {
        snapshot == null || !isTorEnabled || torCheckState == TorCheckState.FAILING -> SlowTorWork.None
        snapshot.synchronizerError is SynchronizerError.Setup -> SlowTorWork.None
        snapshot.status == Synchronizer.Status.SYNCED -> SlowTorWork.None
        !snapshot.isChainTipFresh -> SlowTorWork.Connecting
        snapshot.status != Synchronizer.Status.SYNCING -> SlowTorWork.Waiting
        else -> SlowTorWork.Syncing((snapshot.progress.decimal * PERMILLE).roundToInt())
    }

internal data class SlowTorConditions(
    /** There is a wallet and Tor is on. */
    val isTorInUse: Boolean = false,
    val work: SlowTorWork = SlowTorWork.None,
    val isOnline: Boolean = false,
    val isInForeground: Boolean = false,
    /** The private connection is out of reach, which may be the reason instead of a slow Tor. */
    val isPrivateConnectionDown: Boolean = false,
    /** Changes with every change of the list of transactions. */
    val transactionsRevision: Int = 0,
) {
    val canCount = work != SlowTorWork.None && isOnline && isInForeground

    /** The time says nothing about Tor now. A Tor that is starting does not need the private connection. */
    val isPaused = work == SlowTorWork.Waiting || (work is SlowTorWork.Syncing && isPrivateConnectionDown)
}

internal enum class SlowTorPhase {
    /** There is nothing to count. */
    IDLE,

    /** Tor has not been slow for long enough yet. */
    COUNTING,

    /** Long enough: the offer can be shown once nothing holds it back. */
    DUE,

    /** The offer is on the screen. */
    OFFERED,

    /** The user has closed the sheet, and nothing is offered again until a new session. */
    ANSWERED,
}

/** What a count is about. */
internal enum class SlowTorReason { CONNECTING, SYNCING }

/**
 * Decides when to offer to turn off a Tor over which the sync barely moves: once it has barely moved for
 * [SLOW_TOR_LIMIT_SECONDS]. A value with nothing but its [conditions] has forgotten everything it counted.
 */
internal data class SlowTorOffer(
    val conditions: SlowTorConditions = SlowTorConditions(),
    val phase: SlowTorPhase = SlowTorPhase.IDLE,
    val reason: SlowTorReason? = null,
    /** When the count reaches the limit, or null while no count runs. */
    val deadline: ComparableTimeMark? = null,
    /** What is left to count from the last start or pause on. */
    private val remaining: Duration = SLOW_TOR_LIMIT_SECONDS.seconds,
    /** The progress of the sync when the count began, and the last one the count saw. */
    private val startPermille: Int? = null,
    private val lastPermille: Int? = null,
) {
    val isReadyToShow =
        phase == SlowTorPhase.DUE && !conditions.isPaused && !conditions.isPrivateConnectionDown

    val isFollowingTransactions =
        conditions.work != SlowTorWork.None && conditions.isInForeground && phase != SlowTorPhase.ANSWERED

    val gainedPermille = if (startPermille != null && lastPermille != null) lastPermille - startPermille else 0

    /**
     * The progress that does not restart the count, or null while no sync is counted. A lower one means that the wallet
     * found new work and measures from a new start.
     */
    private val unmovedPermille =
        if (startPermille != null && lastPermille != null) {
            lastPermille until startPermille + SLOW_TOR_PROGRESS_PERMILLE
        } else {
            null
        }

    /** An open offer outlasts whatever may pass while it is read, but not the end of what it is about. */
    private val isOfferOver =
        conditions.work == SlowTorWork.None ||
            !conditions.isInForeground ||
            (reason == SlowTorReason.CONNECTING && conditions.work != SlowTorWork.Connecting)

    fun follow(
        next: SlowTorConditions,
        now: ComparableTimeMark
    ): SlowTorOffer {
        val followed = copy(conditions = next)
        val isKept =
            phase == SlowTorPhase.ANSWERED || (phase == SlowTorPhase.OFFERED && !followed.isOfferOver)
        return when {
            !next.isTorInUse -> SlowTorOffer(next)
            isKept -> followed
            phase == SlowTorPhase.OFFERED || isNewCount(next) -> SlowTorOffer(next).counted(now)
            else -> followed.counted(now)
        }
    }

    fun timePassed(now: ComparableTimeMark) =
        if (deadline != null && now >= deadline) copy(phase = SlowTorPhase.DUE, deadline = null) else this

    fun presented() = if (isReadyToShow) copy(phase = SlowTorPhase.OFFERED) else this

    /** The offer is gone without an answer. */
    fun closed(now: ComparableTimeMark) = if (phase == SlowTorPhase.OFFERED) newSession(now) else this

    /** The sheet can be open for a Tor that fails too, so this counts in every phase. */
    fun answered() = SlowTorOffer(conditions, SlowTorPhase.ANSWERED)

    fun newSession(now: ComparableTimeMark) = SlowTorOffer(conditions).counted(now)

    /** Whether something moved, or what is counted is no longer the same. */
    private fun isNewCount(next: SlowTorConditions) =
        next.transactionsRevision != conditions.transactionsRevision ||
            when (next.work) {
                SlowTorWork.None -> false
                SlowTorWork.Connecting -> reason == SlowTorReason.SYNCING
                SlowTorWork.Waiting -> reason == SlowTorReason.CONNECTING
                is SlowTorWork.Syncing -> reason != null && unmovedPermille?.contains(next.work.permille) != true
            }

    /** Starts, goes on with or ends the count, whichever the conditions ask for. */
    private fun counted(now: ComparableTimeMark): SlowTorOffer =
        if (conditions.canCount) withWork().withClock(now) else SlowTorOffer(conditions)

    private fun withWork(): SlowTorOffer {
        val counting = if (phase == SlowTorPhase.IDLE) SlowTorPhase.COUNTING else phase
        return when (val work = conditions.work) {
            SlowTorWork.None, SlowTorWork.Waiting -> {
                this
            }

            SlowTorWork.Connecting -> {
                copy(phase = counting, reason = SlowTorReason.CONNECTING)
            }

            is SlowTorWork.Syncing -> {
                copy(
                    phase = counting,
                    reason = SlowTorReason.SYNCING,
                    startPermille = startPermille ?: work.permille,
                    lastPermille = work.permille,
                )
            }
        }
    }

    private fun withClock(now: ComparableTimeMark) =
        when {
            phase != SlowTorPhase.COUNTING -> this
            !conditions.isPaused -> copy(deadline = deadline ?: (now + remaining))
            deadline != null -> copy(deadline = null, remaining = (deadline - now).coerceAtLeast(ZERO))
            else -> this
        }
}

private const val SLOW_TOR_LIMIT_SECONDS = 60

/** A sync that gains less than this since the count began has made almost no progress. */
private const val SLOW_TOR_PROGRESS_PERMILLE = 5

private const val PERMILLE = 1000
