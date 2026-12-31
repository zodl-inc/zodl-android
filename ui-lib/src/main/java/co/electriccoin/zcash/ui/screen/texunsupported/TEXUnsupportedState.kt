package co.electriccoin.zcash.ui.screen.texunsupported

import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation

data class TEXUnsupportedState(
    val isLedger: Boolean = false,
    override val back: BackNavigation,
) : ModalBottomSheetState
