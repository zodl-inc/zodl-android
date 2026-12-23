package co.electriccoin.zcash.ui.screen.viewingkey.alreadyimported

import androidx.lifecycle.ViewModel
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.design.util.BackNavigation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Closing the sheet ends the import flow: the account it would add is already in the wallet.
 */
internal class AlreadyImportedVKVM(
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    val state: StateFlow<AlreadyImportedVKState> =
        MutableStateFlow(AlreadyImportedVKState.create(back = predictiveBack)).asStateFlow()

    private fun onBack() = navigationRouter.backToRoot()
}
