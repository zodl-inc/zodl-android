package co.electriccoin.zcash.ui.screen.connectledger.connect

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun LedgerConnectScreen() {
    val vm = koinViewModel<LedgerConnectVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    LedgerConnectView(state)
}

@Serializable
data object LedgerConnectArgs
