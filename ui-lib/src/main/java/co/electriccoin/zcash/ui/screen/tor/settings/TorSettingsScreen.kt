package co.electriccoin.zcash.ui.screen.tor.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun TorSettingsScreen() {
    val vm = koinViewModel<TorSettingsVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state?.back)
    state?.let { TorSettingsView(state = it) }
}

@Serializable
object TorSettingsArgs
