package co.electriccoin.zcash.ui.screen.deletewallet

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.CheckboxState
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationState
import co.electriccoin.zcash.ui.design.util.BackNavigation

data class ResetZashiState(
    val back: BackNavigation,
    val checkboxState: CheckboxState,
    val buttonState: ButtonState,
    val confirmationDialog: ZashiConfirmationState?,
)
