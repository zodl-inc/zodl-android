package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.TPQBalance
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.provider.PersistableWalletProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.provider.rawWalletBalances
import co.electriccoin.zcash.ui.common.provider.retainWhileWalletExists
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Observes what the selected account holds at its own PQ transparent address; null until balances are known. */
class GetTPQBalanceUseCase(
    private val synchronizerProvider: SynchronizerProvider,
    private val accountDataSource: AccountDataSource,
    private val persistableWalletProvider: PersistableWalletProvider,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(): Flow<TPQBalance?> =
        accountDataSource.selectedAccount
            .flatMapLatest { account ->
                if (account == null) {
                    flowOf(null)
                } else {
                    synchronizerProvider
                        .rawWalletBalances()
                        .map { balances -> balances?.get(account.sdkAccount.accountUuid)?.tpq }
                        .retainWhileWalletExists(persistableWalletProvider)
                }
            }
}
