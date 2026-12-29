package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.awaitUncovered
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.ifOnTop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.seconds

/** What [SaplingMigrationGuard] answered to a screen that waits for a running sync to end. */
internal sealed interface SaplingEligibility {
    data class Eligible(
        val account: ZodlAccount
    ) : SaplingEligibility

    data object Rejected : SaplingEligibility

    data object NotSynced : SaplingEligibility
}

/**
 * The answer of [requireAccount], one of the [SaplingMigrationGuard] checks. While the wallet is syncing, as it briefly
 * does on every new block, waits up to [SYNC_WAIT_TIMEOUT] for it to finish and asks again.
 * [SaplingEligibility.NotSynced] means the sync outlasted the wait. A wallet that is neither synced nor syncing, such
 * as a stopped or disconnected one, is rejected, as waiting will not help.
 */
internal suspend fun WalletSnapshotDataSource.awaitSaplingEligibility(
    requireAccount: suspend () -> ZodlAccount
): SaplingEligibility {
    val first = readSaplingEligibility(requireAccount)
    if (first != SaplingEligibility.NotSynced) return first
    return withTimeoutOrNull(SYNC_WAIT_TIMEOUT) {
        var latest = first
        while (latest == SaplingEligibility.NotSynced && awaitSyncEnd()) {
            latest = readSaplingEligibility(requireAccount)
        }
        latest.takeUnless { it == SaplingEligibility.NotSynced } ?: SaplingEligibility.Rejected
    } ?: SaplingEligibility.NotSynced
}

/**
 * The account [check] allows to act on. An entry that is no longer eligible (account switched, a run already active,
 * funds gone or suppressed) leaves [route] instead of offering a stale action. A sync that outlasts the wait fails.
 */
internal suspend fun NavigationRouter.requireSaplingAccountOrLeave(
    route: KClass<*>,
    check: suspend () -> SaplingEligibility
): ZodlAccount {
    var eligibility = check()
    while (eligibility == SaplingEligibility.Rejected) {
        leaveUnlessCovered(route)
        eligibility = check()
    }
    return checkNotNull(eligibility as? SaplingEligibility.Eligible) { "The wallet is still syncing" }.account
}

/**
 * Leaves [route]. If it is not on top, returns once it is again, so the caller can check anew; if it does leave, this
 * never returns, as the view model is cleared.
 */
private suspend fun NavigationRouter.leaveUnlessCovered(route: KClass<*>) {
    val dropped = Job()
    ifOnTop(route, NavigationCommand.Back) { dropped.complete() }
    dropped.join()
    awaitUncovered(route)
}

/** Suspends while the wallet is syncing; true when it ended up synced. */
private suspend fun WalletSnapshotDataSource.awaitSyncEnd(): Boolean =
    observe().first { it?.status != Synchronizer.Status.SYNCING }?.status == Synchronizer.Status.SYNCED

private suspend fun readSaplingEligibility(requireAccount: suspend () -> ZodlAccount): SaplingEligibility =
    try {
        SaplingEligibility.Eligible(requireAccount())
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("SwallowedException") e: SaplingMigrationIneligibleException
    ) {
        if (e.reason == SaplingMigrationIneligibility.NOT_SYNCED) {
            SaplingEligibility.NotSynced
        } else {
            SaplingEligibility.Rejected
        }
    } catch (
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception
    ) {
        SaplingEligibility.Rejected
    }

private val SYNC_WAIT_TIMEOUT = 30.seconds
