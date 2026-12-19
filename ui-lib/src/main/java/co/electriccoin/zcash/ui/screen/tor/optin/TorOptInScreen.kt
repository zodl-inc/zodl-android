package co.electriccoin.zcash.ui.screen.tor.optin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun TorOptInScreen() {
    val vm = koinViewModel<TorOptInVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    TorOptInView(state = state)
}

@Serializable
object TorOptInArgs
