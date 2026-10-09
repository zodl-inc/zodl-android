package co.electriccoin.zcash.ui.screen.connectkeystone.connect

import androidx.lifecycle.ViewModel
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.screen.connectkeystone.explainer.KeystoneExplainerScreenArgs
import co.electriccoin.zcash.ui.screen.scankeystone.ScanKeystoneSignInRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class KeystoneConnectVM(
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    val state: StateFlow<KeystoneConnectState> =
        MutableStateFlow(
            KeystoneConnectState(
                back = predictiveBack,
                onContinueClick = ::onContinue,
                onViewKeystoneTutorialClicked = ::onViewKeystoneTutorial,
            )
        ).asStateFlow()

    private fun onBack() = navigationRouter.back()

    private fun onContinue() = navigationRouter.forward(ScanKeystoneSignInRequest)

    private fun onViewKeystoneTutorial() = navigationRouter.forward(KeystoneExplainerScreenArgs)
}
