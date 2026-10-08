package co.electriccoin.zcash.ui.screen.ironwood

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation

data class IronwoodAnnouncementState(
    val onGuideClick: () -> Unit,
    val primaryButton: ButtonState,
    val back: BackNavigation,
)
