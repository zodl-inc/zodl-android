package co.electriccoin.zcash.ui.screen.balances.spendable

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import cash.z.ecc.sdk.extension.typicalFee
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.LoadedAccountBalances
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.isTransparentLockedForNow
import co.electriccoin.zcash.ui.common.repository.SYNC_NOTICE_DELAY
import co.electriccoin.zcash.ui.common.repository.isHeldFor
import co.electriccoin.zcash.ui.common.repository.isPending
import co.electriccoin.zcash.ui.common.usecase.GetIsShieldReadyUseCase
import co.electriccoin.zcash.ui.common.usecase.GetIsWalletSyncingUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTransactionsUseCase
import co.electriccoin.zcash.ui.common.usecase.ListTransactionData
import co.electriccoin.zcash.ui.common.usecase.ShieldFundsUseCase
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.TickerLocation.HIDDEN
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.loadingImageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.util.CURRENCY_TICKER
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn

class SpendableBalanceVM(
    accountDataSource: AccountDataSource,
    getTransactions: GetTransactionsUseCase,
    private val navigationRouter: NavigationRouter,
    private val shieldFunds: ShieldFundsUseCase,
    getIsWalletSyncing: GetIsWalletSyncingUseCase,
    getIsShieldReady: GetIsShieldReadyUseCase,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    /**
     * Shield is disabled until [GetIsShieldReadyUseCase] says it is ready, so also while the wallet syncs. Once the
     * sync has kept going for [co.electriccoin.zcash.ui.common.repository.SYNC_NOTICE_DELAY] the sheet says why.
     */
    private val shieldSync =
        combine(
            getIsWalletSyncing.observe(),
            getIsWalletSyncing.observe().isHeldFor(SYNC_NOTICE_DELAY),
            getIsShieldReady.observe(),
        ) { isSyncing, isNoticeDue, isShieldReady ->
            ShieldSync(
                isSyncing = isSyncing,
                isNoticeDue = isSyncing && isNoticeDue,
                isShieldReady = isShieldReady
            )
        }

    val state =
        combine(
            accountDataSource.selectedAccount,
            getTransactions.observe(),
            shieldSync,
        ) { account, transactions, sync ->
            createState(account, transactions, sync)
        }.filterNotNull()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
                initialValue =
                    createState(
                        account =
                            accountDataSource.allAccounts.value
                                .orEmpty()
                                .firstOrNull { it.isSelected },
                        transactions = null,
                        sync = ShieldSync(isSyncing = false, isNoticeDue = false, isShieldReady = true)
                    )
            )

    @Suppress("ReturnCount")
    private fun createState(
        account: WalletAccount?,
        transactions: List<ListTransactionData>?,
        sync: ShieldSync,
    ): SpendableBalanceState? {
        if (account == null) return null
        val balances = account.loadedBalances ?: return null
        val canShield = account.isSpendable && balances.isShieldingAvailable
        return SpendableBalanceState(
            title = stringRes(R.string.balances_spendableBalance_title),
            message = createMessage(account, balances, transactions, canShield, sync),
            positive = createPositiveButton(canShield),
            back = predictiveBack,
            rows = createInfoRows(balances, transactions),
            shieldButton = createShieldButtonState(balances, canShield, sync)
        )
    }

    private fun createMessage(
        account: WalletAccount,
        balances: LoadedAccountBalances,
        transactions: List<ListTransactionData>?,
        canShield: Boolean,
        sync: ShieldSync,
    ): StringResource {
        val pending =
            when {
                balances.isAllShielded -> {
                    stringRes(R.string.balances_everythingDone)
                }

                balances.totalBalance > balances.spendableShieldedBalance &&
                    transactions.orEmpty().any { it.transaction.isPending } -> {
                    stringRes(R.string.balances_infoPending)
                }

                account.isTransparentLockedForNow && !sync.isSyncing -> {
                    stringRes(R.string.balances_infoTransparentLocked)
                }

                balances.totalBalance > balances.spendableShieldedBalance -> {
                    stringRes(R.string.balances_infoSyncing)
                }

                else -> {
                    null
                }
            }

        val shielding =
            if (sync.isNoticeDue) {
                stringRes(R.string.balances_shieldAfterSync)
            } else {
                stringRes(
                    R.string.balances_infoShielding,
                    CURRENCY_TICKER,
                    stringRes(Zatoshi.typicalFee, HIDDEN),
                    CURRENCY_TICKER
                )
            }.takeIf { canShield }

        return if (pending != null && shielding != null) {
            pending + stringRes("\n\n") + shielding
        } else {
            pending ?: shielding ?: stringRes("")
        }
    }

    private fun createPositiveButton(canShield: Boolean) =
        ButtonState(
            text =
                if (canShield) {
                    stringRes(co.electriccoin.zcash.ui.design.R.string.balances_dismiss)
                } else {
                    stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok)
                },
            onClick = ::onBack
        )

    private fun createInfoRows(
        balances: LoadedAccountBalances,
        transactions: List<ListTransactionData>?
    ): List<SpendableBalanceRowState> {
        val hasPendingTransaction = transactions.orEmpty().any { it.transaction.isPending }
        return listOfNotNull(
            SpendableBalanceRowState(
                title = stringRes(R.string.balances_spendableBalance),
                icon = imageRes(R.drawable.ic_balance_shield),
                value =
                    stringRes(balances.spendableShieldedBalance)
            ),
            when {
                balances.totalShieldedBalance > balances.spendableShieldedOnlyBalance &&
                    balances.isShieldedPending &&
                    hasPendingTransaction -> {
                    SpendableBalanceRowState(
                        title = stringRes(R.string.balances_pending),
                        icon = loadingImageRes(),
                        value = stringRes(balances.pendingShieldedBalance)
                    )
                }

                balances.totalShieldedBalance > balances.spendableShieldedOnlyBalance && hasPendingTransaction -> {
                    SpendableBalanceRowState(
                        title = stringRes(R.string.balances_pending),
                        icon = loadingImageRes(),
                        value =
                            stringRes(balances.totalShieldedBalance - balances.spendableShieldedOnlyBalance)
                    )
                }

                else -> {
                    null
                }
            },
        )
    }

    private fun createShieldButtonState(
        balances: LoadedAccountBalances,
        canShield: Boolean,
        sync: ShieldSync,
    ): SpendableBalanceShieldButtonState? =
        SpendableBalanceShieldButtonState(
            amount = balances.shieldableTransparentBalance,
            onShieldClick = ::onShieldClick,
            isEnabled = sync.isShieldReady
        ).takeIf { canShield }

    private fun onBack() = navigationRouter.back()

    private fun onShieldClick() = shieldFunds(closeCurrentScreen = true)
}

/** [isNoticeDue]: the sync has kept going for the notice delay. [isShieldReady]: see [GetIsShieldReadyUseCase]. */
private data class ShieldSync(
    val isSyncing: Boolean,
    val isNoticeDue: Boolean,
    val isShieldReady: Boolean,
)
