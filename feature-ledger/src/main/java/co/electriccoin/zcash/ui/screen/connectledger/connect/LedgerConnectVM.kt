package co.electriccoin.zcash.ui.screen.connectledger.connect

import androidx.lifecycle.ViewModel
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.screen.connectledger.turnon.LedgerTurnOnArgs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class LedgerConnectVM(
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    val state: StateFlow<LedgerConnectState> =
        MutableStateFlow(
            LedgerConnectState(
                back = predictiveBack,
                onContinueClick = ::onContinue,
            )
        ).asStateFlow()

    private fun onBack() = navigationRouter.back()

    private fun onContinue() = navigationRouter.forward(LedgerTurnOnArgs)
}
