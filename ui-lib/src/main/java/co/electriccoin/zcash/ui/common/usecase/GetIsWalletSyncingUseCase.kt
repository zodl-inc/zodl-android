package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Whether the wallet is catching up with the chain tip, that is its status is [Synchronizer.Status.SYNCING]; false
 * while there is no synchronizer yet.
 *
 * The SDK refuses to shield while the wallet is behind the chain tip; [GetIsShieldReadyUseCase] is the answer for the
 * places that offer Shield.
 */
class GetIsWalletSyncingUseCase(
    private val walletSnapshotDataSource: WalletSnapshotDataSource,
) {
    fun observe(): Flow<Boolean> =
        walletSnapshotDataSource
            .observe()
            .map { it?.status == Synchronizer.Status.SYNCING }
            .distinctUntilChanged()
}
