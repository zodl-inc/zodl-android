package co.electriccoin.zcash.ui.screen.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation

/**
 * The state of an info sheet whose only action is going back, built by info screens that have no ViewModel.
 */
data class InfoSheetState(
    override val back: BackNavigation,
) : ModalBottomSheetState

@Composable
fun rememberInfoSheetState(navigationRouter: NavigationRouter): InfoSheetState =
    remember(navigationRouter) { InfoSheetState(back = BackNavigation.PredictiveBack(navigationRouter::back)) }
