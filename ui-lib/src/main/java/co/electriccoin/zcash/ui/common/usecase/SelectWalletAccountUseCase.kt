package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.ifOnTop
import co.electriccoin.zcash.ui.screen.accountlist.AccountListArgs

class SelectWalletAccountUseCase(
    private val accountDataSource: AccountDataSource,
    private val navigationRouter: NavigationRouter
) {
    /**
     * @param navigateBack Whether selecting also pops the account picker, if the user has not left it
     *        meanwhile. A caller that navigates somewhere else afterwards passes false, so one tap
     *        issues one navigation command.
     */
    suspend operator fun invoke(
        account: WalletAccount,
        navigateBack: Boolean = true
    ) {
        accountDataSource.selectAccount(account)
        if (navigateBack) {
            navigationRouter.ifOnTop(AccountListArgs::class, NavigationCommand.Back)
        }
    }
}
