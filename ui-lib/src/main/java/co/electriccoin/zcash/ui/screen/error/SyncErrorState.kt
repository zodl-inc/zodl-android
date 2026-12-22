package co.electriccoin.zcash.ui.screen.error

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation

data class SyncErrorState(
    val tryAgain: ButtonState,
    val switchServer: ButtonState,
    val disableTor: ButtonState?,
    val support: ButtonState,
    override val back: BackNavigation
) : ModalBottomSheetState
