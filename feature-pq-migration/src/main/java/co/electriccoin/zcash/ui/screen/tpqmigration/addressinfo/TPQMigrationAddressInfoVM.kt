package co.electriccoin.zcash.ui.screen.tpqmigration.addressinfo

import androidx.lifecycle.ViewModel
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.design.util.BackNavigation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class TPQMigrationAddressInfoVM(
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    val state: StateFlow<TPQMigrationAddressInfoState> =
        MutableStateFlow(TPQMigrationAddressInfoState.create(back = predictiveBack))

    private fun onBack() = navigationRouter.back()
}
