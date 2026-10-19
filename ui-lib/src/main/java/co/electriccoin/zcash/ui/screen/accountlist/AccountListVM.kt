package co.electriccoin.zcash.ui.screen.accountlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.HWWalletAccount
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZashiAccount
import co.electriccoin.zcash.ui.common.usecase.GetWalletAccountsUseCase
import co.electriccoin.zcash.ui.common.usecase.SelectWalletAccountUseCase
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByAddress
import co.electriccoin.zcash.ui.screen.choosehwwallet.ChooseHWWalletArgs
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AccountListVM(
    getWalletAccounts: GetWalletAccountsUseCase,
    private val selectWalletAccount: SelectWalletAccountUseCase,
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    val state =
        getWalletAccounts
            .observe()
            .map { accounts ->
                AccountListState(
                    items =
                        accounts?.map { account ->
                            ZashiAccountListItemState(
                                title = account.name,
                                subtitle = stringResByAddress(account.unifiedAddress),
                                icon =
                                    when (account) {
                                        is KeystoneAccount -> R.drawable.ic_item_keystone
                                        is LedgerAccount -> R.drawable.ic_item_ledger
                                        is ZashiAccount -> R.drawable.ic_item_zashi
                                    },
                                isSelected = account.isSelected,
                                onClick = { onAccountClicked(account) }
                            )
                        },
                    isLoading = accounts == null,
                    back = predictiveBack,
                    addWalletButton =
                        ButtonState(
                            text = stringRes(co.electriccoin.zcash.ui.R.string.hwWallet_connect),
                            style = ButtonStyle.SECONDARY,
                            onClick = ::onAddWalletButtonClicked
                        ).takeIf { hasUnconnectedHWVendor(accounts) }
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Companion.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
                initialValue = null
            )

    /**
     * The call to action disappears only once every supported vendor is connected; the Figma
     * "maxed out" variant is exactly the Zodl + Keystone + Ledger case.
     */
    private fun hasUnconnectedHWVendor(accounts: List<WalletAccount>?): Boolean {
        val loaded = accounts ?: return false
        return loaded.count { it is HWWalletAccount } < SUPPORTED_HW_VENDORS
    }

    private fun onAccountClicked(account: WalletAccount) =
        viewModelScope.launch {
            selectWalletAccount(account)
        }

    /**
     * The account list is a dialog destination, which nav-compose pops anyway once a screen opens on top of it;
     * replace states that hand-over here instead of leaving it to the navigation library.
     */
    private fun onAddWalletButtonClicked() = navigationRouter.replace(ChooseHWWalletArgs)

    private fun onBack() = navigationRouter.back()
}

private const val SUPPORTED_HW_VENDORS = 2
