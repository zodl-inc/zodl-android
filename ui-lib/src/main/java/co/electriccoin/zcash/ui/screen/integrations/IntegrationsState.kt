package co.electriccoin.zcash.ui.screen.integrations

import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.component.listitem.ListItemState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource

data class IntegrationsState(
    val disabledInfo: StringResource?,
    val items: List<ListItemState>,
    val showFooter: Boolean = true,
    override val back: BackNavigation,
) : ModalBottomSheetState
