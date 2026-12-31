package co.electriccoin.zcash.ui.screen.restore.estimation

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource

data class RestoreEstimationState(
    val title: StringResource,
    val subtitle: StringResource,
    val message: StyledStringResource,
    val text: StringResource,
    val back: BackNavigation,
    val dialogButton: IconButtonState?,
    val copy: ButtonState,
    val restore: ButtonState,
)
