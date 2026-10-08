package co.electriccoin.zcash.ui.screen.swap.info

import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation

data class SwapInfoState(
    override val back: BackNavigation,
    val onLearnMoreClick: () -> Unit
) : ModalBottomSheetState
