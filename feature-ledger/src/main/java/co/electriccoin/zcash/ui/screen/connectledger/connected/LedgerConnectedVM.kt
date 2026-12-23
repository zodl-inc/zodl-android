package co.electriccoin.zcash.ui.screen.connectledger.connected

import androidx.lifecycle.ViewModel
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.design.util.BackNavigation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The end of enrollment: Close and system back both unwind to the wallet root.
 */
class LedgerConnectedVM(
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    private val backHandler = BackNavigation.BackHandler(::onBack)

    val state: StateFlow<LedgerConnectedState> =
        MutableStateFlow(
            LedgerConnectedState(back = backHandler)
        ).asStateFlow()

    private fun onBack() = navigationRouter.backToRoot()
}
