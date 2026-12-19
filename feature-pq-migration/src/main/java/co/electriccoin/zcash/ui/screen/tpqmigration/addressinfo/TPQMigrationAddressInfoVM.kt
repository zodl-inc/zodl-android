package co.electriccoin.zcash.ui.screen.tpqmigration.addressinfo

import androidx.lifecycle.ViewModel
import co.electriccoin.zcash.ui.NavigationRouter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class TPQMigrationAddressInfoVM(
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    val state: StateFlow<TPQMigrationAddressInfoState> =
        MutableStateFlow(TPQMigrationAddressInfoState.create(onBack = ::onBack))

    private fun onBack() = navigationRouter.back()
}
