package co.electriccoin.zcash.ui.screen.swap.mismatch

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource

data class SwapQuoteMismatchState(
    val title: StringResource,
    val paragraphs: List<StringResource>,
    val goBackButton: ButtonState,
    val reportButton: ButtonState,
    override val back: BackNavigation,
) : ModalBottomSheetState
