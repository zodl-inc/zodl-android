package co.electriccoin.zcash.ui.screen.home.backup

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.CheckboxState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation

data class WalletBackupInfoState(
    override val back: BackNavigation,
    val checkboxState: CheckboxState?,
    val primaryButton: ButtonState,
    val secondaryButton: ButtonState
) : ModalBottomSheetState
