package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.OrchardMigrationSdk
import cash.z.ecc.android.sdk.model.TransactionPool
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Marks an account's Sapling leftover as unspendable through [OrchardMigrationSdk.lockRemainingBalance]; no other pool
 * is touched. The balance is checked again first, as a larger one that can be migrated may have arrived meanwhile;
 * nothing is locked unless the answer is [SaplingEligibility.Eligible].
 *
 * Nothing is persisted: the lock lives in the balance, and a later deposit is a new leftover. Stepping aside only hides
 * the banner until the balance reflects the lock. Once the lock has started, leaving the screen does not interrupt it.
 */
class LockSaplingBalanceUseCase(
    private val saplingMigrationGuard: SaplingMigrationGuard,
    private val walletSnapshotDataSource: WalletSnapshotDataSource,
    private val getOrchardMigrationSdk: GetOrchardMigrationSdkUseCase,
) {
    internal suspend operator fun invoke(accountKeyId: String): SaplingEligibility {
        val eligibility =
            walletSnapshotDataSource.awaitSaplingEligibility { saplingMigrationGuard.requireLeftover(accountKeyId) }
        if (eligibility is SaplingEligibility.Eligible) {
            val available = checkNotNull(eligibility.account.saplingBalance) { "Sapling balance unavailable" }.available
            val sdk = checkNotNull(getOrchardMigrationSdk(accountKeyId)) { "No account to lock the Sapling balance of" }
            withContext(NonCancellable) {
                sdk.lockRemainingBalance(TransactionPool.SAPLING)
                saplingMigrationGuard.stepAside(accountKeyId, available.value)
            }
        }
        return eligibility
    }
}
