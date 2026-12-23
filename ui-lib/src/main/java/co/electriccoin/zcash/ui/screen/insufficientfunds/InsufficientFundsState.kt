package co.electriccoin.zcash.ui.screen.insufficientfunds

import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation

data class InsufficientFundsState(
    override val back: BackNavigation,
) : ModalBottomSheetState
