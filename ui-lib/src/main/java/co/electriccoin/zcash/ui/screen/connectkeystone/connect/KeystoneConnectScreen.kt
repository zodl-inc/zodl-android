package co.electriccoin.zcash.ui.screen.connectkeystone.connect

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun ConnectKeystoneScreen() {
    val vm = koinViewModel<KeystoneConnectVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    ConnectKeystoneView(state)
}

@Serializable
object ConnectKeystoneArgs
