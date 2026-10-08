package co.electriccoin.zcash.ui.screen.advancedsettings

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.listitem.ListItemState
import co.electriccoin.zcash.ui.design.util.BackNavigation

data class AdvancedSettingsState(
    val back: BackNavigation,
    val items: List<ListItemState>,
    val deleteButton: ButtonState,
)
