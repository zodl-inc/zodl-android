package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toKotlinInstant

/**
 * Whether this swap's status is polled with a backoff: a swap of a provider with a memo deposit to a shared address,
 * every SwapKit-routed provider, whose `/track` calls share one API key and its rate limit across installs. Such a
 * swap usually completes within minutes of its deposit or not for a long while, so it is asked often only at first.
 * A NEAR swap keeps its fixed cadence.
 */
internal val TransactionSwapMetadata.isStatusPolledWithBackoff: Boolean
    get() = SwapProvider.from(provider).isDepositAddressShared

/**
 * The pause before a backed-off swap's status is asked again, by the time since its deposit was saved
 * ([TransactionSwapMetadata.lastUpdated], which status updates leave unchanged): [EARLY_POLL_INTERVAL_SECONDS] for the
 * first [EARLY_POLL_WINDOW_MINUTES], then [MIDDLE_POLL_INTERVAL_SECONDS] until [MIDDLE_POLL_WINDOW_MINUTES], then
 * [LATE_POLL_INTERVAL_MINUTES].
 */
internal fun backedOffStatusPollInterval(sinceDeposit: Duration): Duration =
    when {
        sinceDeposit < EARLY_POLL_WINDOW_MINUTES.minutes -> EARLY_POLL_INTERVAL_SECONDS.seconds
        sinceDeposit < MIDDLE_POLL_WINDOW_MINUTES.minutes -> MIDDLE_POLL_INTERVAL_SECONDS.seconds
        else -> LATE_POLL_INTERVAL_MINUTES.minutes
    }

/** [backedOffStatusPollInterval] of this swap at [clock]'s time. */
internal fun TransactionSwapMetadata.backedOffStatusPollInterval(clock: Clock): Duration =
    backedOffStatusPollInterval(clock.now() - lastUpdated.toKotlinInstant())

/**
 * The pause before a status lookup that failed [consecutiveErrors] times in a row is retried: [base] doubled per
 * further failure, never more than [LATE_POLL_INTERVAL_MINUTES].
 */
internal fun statusErrorRetryDelay(base: Duration, consecutiveErrors: Int): Duration {
    val doublings = (consecutiveErrors - 1).coerceIn(0, MAX_DOUBLINGS)
    return (base * (1 shl doublings)).coerceAtMost(LATE_POLL_INTERVAL_MINUTES.minutes)
}

private const val EARLY_POLL_WINDOW_MINUTES = 5

private const val EARLY_POLL_INTERVAL_SECONDS = 15

private const val MIDDLE_POLL_WINDOW_MINUTES = 30

private const val MIDDLE_POLL_INTERVAL_SECONDS = 60

private const val LATE_POLL_INTERVAL_MINUTES = 5

private const val MAX_DOUBLINGS = 10
