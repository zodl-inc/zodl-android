package co.electriccoin.zcash.ui.screen.swap.orconfirmation

import co.electriccoin.zcash.ui.design.component.BigIconButtonState
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource

data class ORSwapConfirmationState(
    val info: IconButtonState,
    val bigIcon: ImageResource,
    val smallIcon: ImageResource,
    val amount: StringResource,
    /** The USD value of [amount], or null when its price is unknown, so none is shown. */
    val amountFiat: StringResource?,
    val onAmountClick: () -> Unit,
    val qr: String,
    val address: StyledStringResource,
    val copyButton: BigIconButtonState,
    val shareButton: BigIconButtonState,
    val footer: StyledStringResource,
    val primaryButton: ButtonState,
    val back: BackNavigation
)
