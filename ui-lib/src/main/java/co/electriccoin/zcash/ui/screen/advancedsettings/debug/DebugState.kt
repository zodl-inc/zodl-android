package co.electriccoin.zcash.ui.screen.advancedsettings.debug

import co.electriccoin.zcash.ui.design.component.ZashiConfirmationState
import co.electriccoin.zcash.ui.design.component.listitem.ListItemState
import co.electriccoin.zcash.ui.design.util.BackNavigation

data class DebugState(
    val items: List<ListItemState>,
    val back: BackNavigation,
    val confirmationDialog: ZashiConfirmationState? = null,
)
