package co.electriccoin.zcash.ui.screen.connectledger.connect

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class LedgerConnectState(
    val back: BackNavigation,
    val onContinueClick: () -> Unit,
) {
    companion object {
        val preview =
            LedgerConnectState(
                back = BackNavigation.PredictiveBack {},
                onContinueClick = {},
            )
    }
}
