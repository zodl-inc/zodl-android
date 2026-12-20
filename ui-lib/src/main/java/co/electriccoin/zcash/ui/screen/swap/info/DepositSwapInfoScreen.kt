package co.electriccoin.zcash.ui.screen.swap.info

import androidx.compose.runtime.Composable
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.screen.common.rememberInfoSheetState
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject

@Composable
fun DepositSwapInfoScreen() {
    val navigationRouter = koinInject<NavigationRouter>()
    val state = rememberInfoSheetState(navigationRouter)
    DepositSwapInfoView(state)
}

@Serializable
data object DepositSwapInfoArgs
