package co.electriccoin.zcash.ui.screen.connectkeystone.connected

import androidx.compose.runtime.Composable
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject

@Composable
fun KeystoneConnectedScreen() {
    val navigationRouter = koinInject<NavigationRouter>()
    val state =
        KeystoneConnectedState(
            onClose = { navigationRouter.backToRoot() },
            back = BackNavigation.BackHandler {},
        )
    ScreenBack(state.back)
    KeystoneConnectedView(state = state)
}

@Serializable
data object KeystoneConnectedArgs
