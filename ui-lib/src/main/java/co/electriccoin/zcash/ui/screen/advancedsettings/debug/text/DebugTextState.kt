package co.electriccoin.zcash.ui.screen.advancedsettings.debug.text

import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource

data class DebugTextState(
    val title: StringResource,
    val text: StringResource,
    override val back: BackNavigation
) : ModalBottomSheetState
