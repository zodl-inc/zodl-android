package co.electriccoin.zcash.ui.screen.restore.length

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource

data class RestoreLengthState(
    val options: List<RestoreLengthOptionState>,
    val nextButton: ButtonState,
    val dialogButton: IconButtonState,
    val back: BackNavigation,
)

data class RestoreLengthOptionState(
    val title: StringResource,
    val isChecked: Boolean,
    val onClick: () -> Unit,
)
