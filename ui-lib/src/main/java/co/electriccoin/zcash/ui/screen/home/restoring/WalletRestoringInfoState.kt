package co.electriccoin.zcash.ui.screen.home.restoring

import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource

data class WalletRestoringInfoState(
    val info: StringResource?,
    override val back: BackNavigation
) : ModalBottomSheetState
