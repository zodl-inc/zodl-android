package co.electriccoin.zcash.ui.screen.swap.slippage

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.component.ZashiDisclaimerState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource

data class SwapSlippageState(
    val picker: SlippagePickerState,
    val info: SwapSlippageInfoState?,
    val warning: ZashiDisclaimerState?,
    val primary: ButtonState,
    override val back: BackNavigation
) : ModalBottomSheetState

data class SwapSlippageInfoState(
    val title: StringResource,
    val additional: StringResource?,
    val mode: Mode,
) {
    enum class Mode { LOW, MEDIUM, HIGH }
}
