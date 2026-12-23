package co.electriccoin.zcash.ui.screen.connectledger.turnon

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class LedgerTurnOnState(
    val back: BackNavigation,
    val onContinueClick: () -> Unit,
) {
    companion object {
        val preview =
            LedgerTurnOnState(
                back = BackNavigation.PredictiveBack {},
                onContinueClick = {},
            )
    }
}
