package co.electriccoin.zcash.ui.screen.migration.review

import cash.z.ecc.android.sdk.model.AccountUuid
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.common.model.toStorageKeyId
import co.electriccoin.zcash.ui.common.usecase.ObservePendingMigrationUseCase
import co.electriccoin.zcash.ui.common.usecase.PendingMigrationException
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationGuard
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationIneligibleException
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import kotlinx.coroutines.CancellationException

/** The review state while an earlier immediate migration is not mined yet: nothing to confirm, only a way back. */
internal fun stillConfirmingReviewState(
    mode: MigrationMode,
    onGoBack: () -> Unit,
) = MigrationReviewState(
    mode = mode,
    totalAmount = stringRes(""),
    estimatedDuration = stringRes(""),
    transfers = emptyList(),
    onConfirm = {},
    back = BackNavigation.BackHandler(onGoBack),
    stillConfirming = MigrationStillConfirmingState(onGoBack = onGoBack),
)

/**
 * [SaplingMigrationGuard.requireEligible], but a refusal while an earlier migration is known to be pending is
 * reported as [PendingMigrationException]. The pending transaction also shrinks the spendable balance, so the guard
 * may refuse for another reason first. An unknown pending state keeps the guard's own error.
 */
internal suspend fun SaplingMigrationGuard.requireEligibleOrPending(
    accountKeyId: String,
    selectedAccountUuid: suspend () -> AccountUuid,
    observePendingMigration: ObservePendingMigrationUseCase,
): WalletAccount =
    try {
        requireEligible(accountKeyId)
    } catch (e: SaplingMigrationIneligibleException) {
        val accountUuid = selectedAccountUuid()
        if (accountUuid.toStorageKeyId() == accountKeyId && observePendingMigration.isKnownPending(accountUuid)) {
            throw PendingMigrationException()
        }
        throw e
    }

private suspend fun ObservePendingMigrationUseCase.isKnownPending(accountUuid: AccountUuid): Boolean =
    try {
        requireNone(accountUuid)
        false
    } catch (_: PendingMigrationException) {
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: IllegalStateException) {
        false
    }
