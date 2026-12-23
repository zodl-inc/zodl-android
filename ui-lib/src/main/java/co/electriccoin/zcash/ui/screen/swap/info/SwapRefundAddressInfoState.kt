package co.electriccoin.zcash.ui.screen.swap.info

import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource

data class SwapRefundAddressInfoState(
    val message: StringResource,
    override val back: BackNavigation
) : ModalBottomSheetState
