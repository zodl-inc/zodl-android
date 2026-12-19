package co.electriccoin.zcash.ui.screen.tpqmigration.help

import androidx.lifecycle.ViewModel
import co.electriccoin.zcash.ui.NavigationRouter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class TPQMigrationHelpVM(
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    val state: StateFlow<TPQMigrationHelpState> = MutableStateFlow(TPQMigrationHelpState.create(onBack = ::onBack))

    private fun onBack() = navigationRouter.back()
}
