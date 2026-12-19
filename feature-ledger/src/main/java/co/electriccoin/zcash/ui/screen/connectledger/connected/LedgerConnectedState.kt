package co.electriccoin.zcash.ui.screen.connectledger.connected

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class LedgerConnectedState(
    val back: BackNavigation,
) {
    companion object {
        val preview = LedgerConnectedState(back = BackNavigation.PredictiveBack {})
    }
}
