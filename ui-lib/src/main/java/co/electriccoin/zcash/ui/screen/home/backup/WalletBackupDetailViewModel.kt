package co.electriccoin.zcash.ui.screen.home.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.usecase.NavigateToWalletBackupUseCase
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.screen.restore.info.SeedInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class WalletBackupDetailViewModel(
    private val args: WalletBackupDetail,
    private val navigationRouter: NavigationRouter,
    private val navigateToWalletBackup: NavigateToWalletBackupUseCase
) : ViewModel() {
    private val backHandler = BackNavigation.BackHandler(::onBack)

    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    val state =
        MutableStateFlow(
            WalletBackupDetailState(
                back =
                    if (args.isOpenedFromSeedBackupInfo) {
                        backHandler
                    } else {
                        predictiveBack
                    },
                onNextClick = ::onNextClick,
                onInfoClick = ::onInfoClick
            )
        ).asStateFlow()

    private fun onNextClick() =
        viewModelScope.launch {
            navigateToWalletBackup(true)
        }

    private fun onInfoClick() {
        navigationRouter.forward(SeedInfo)
    }

    private fun onBack() {
        if (args.isOpenedFromSeedBackupInfo) {
            navigationRouter.replace(SeedBackupInfo)
        } else {
            navigationRouter.back()
        }
    }
}
