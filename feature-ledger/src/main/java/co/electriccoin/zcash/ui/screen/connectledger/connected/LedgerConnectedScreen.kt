package co.electriccoin.zcash.ui.screen.connectledger.connected

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun LedgerConnectedScreen() {
    val vm = koinViewModel<LedgerConnectedVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    LedgerConnectedView(state)
}

@Serializable
data object LedgerConnectedArgs
