package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.WalletAccount
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Whether the selected account's transparent funds can be shielded now, for every place that offers Shield: the home
 * message, the shield info sheet and the spendable balance sheet. True while there is no synchronizer yet.
 *
 * It is false while the wallet syncs ([GetIsWalletSyncingUseCase]), and right after the start while the locked amount
 * ([WalletAccount.transparentLockedBalance]) is not known: the SDK first publishes the balance stored in the wallet
 * database, without that amount, so [WalletAccount.shieldableTransparentBalance] can still include locked funds.
 *
 * An unknown locked amount counts only during [Synchronizer.Status.INITIALIZING]. In any other status it can stay
 * unknown for good (the engine failed to start, or a synchronizer that never reports it), and Shield must not stay
 * disabled then.
 */
class GetIsShieldReadyUseCase(
    private val accountDataSource: AccountDataSource,
    private val walletSnapshotDataSource: WalletSnapshotDataSource,
    private val getIsWalletSyncing: GetIsWalletSyncingUseCase,
) {
    fun observe(): Flow<Boolean> =
        combine(
            accountDataSource.selectedAccount,
            walletSnapshotDataSource.observe(),
            getIsWalletSyncing.observe(),
        ) { account, snapshot, isSyncing ->
            val isLockedAmountPending =
                snapshot?.status == Synchronizer.Status.INITIALIZING && account?.transparentLockedBalance == null
            !isSyncing && !isLockedAmountPending
        }.distinctUntilChanged()
}
