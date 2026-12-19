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
 * The SDK refuses to shield while the wallet is behind the chain tip, so every place that offers Shield (the home
 * message, the shield info sheet, the spendable balance sheet) waits on this one answer. If the SDK adds another status
 * that also blocks shielding, this is the only place to change.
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
