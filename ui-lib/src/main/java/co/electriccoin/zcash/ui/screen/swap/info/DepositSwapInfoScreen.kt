package co.electriccoin.zcash.ui.screen.swap.info

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.screen.common.InfoSheetState
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject

@Composable
fun DepositSwapInfoScreen() {
    val navigationRouter = koinInject<NavigationRouter>()
    val state =
        remember(navigationRouter) {
            InfoSheetState(back = BackNavigation.PredictiveBack(navigationRouter::back))
        }
    DepositSwapInfoView(state)
}

@Serializable
data object DepositSwapInfoArgs
