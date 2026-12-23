package co.electriccoin.zcash.ui.screen.common

import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation

data class HeightInfoState(
    override val back: BackNavigation,
) : ModalBottomSheetState
