package co.electriccoin.zcash.ui.screen.scan.thirdparty

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.usecase.RescanQrUseCase
import co.electriccoin.zcash.ui.design.util.BackNavigation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ThirdPartyScanViewModel(
    private val rescanQr: RescanQrUseCase,
    private val navigationRouter: NavigationRouter
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    val state =
        MutableStateFlow(
            ThirdPartyScanState(
                onScanClick = ::onScanClick,
                back = predictiveBack
            )
        ).asStateFlow()

    private fun onScanClick() = viewModelScope.launch { rescanQr() }

    private fun onBack() = navigationRouter.back()
}
