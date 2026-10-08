package co.electriccoin.zcash.ui.screen.common

import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation

/**
 * The state of an info sheet whose only action is going back, built by info screens that have no ViewModel.
 */
data class InfoSheetState(
    override val back: BackNavigation,
) : ModalBottomSheetState
