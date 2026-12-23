package co.electriccoin.zcash.ui.screen.pay.info

import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation

data class PayInfoState(
    override val back: BackNavigation,
    val onLearnMoreClick: () -> Unit
) : ModalBottomSheetState
