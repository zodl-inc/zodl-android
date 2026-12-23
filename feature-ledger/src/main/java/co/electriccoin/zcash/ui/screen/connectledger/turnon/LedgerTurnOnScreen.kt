package co.electriccoin.zcash.ui.screen.connectledger.turnon

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun LedgerTurnOnScreen() {
    val vm = koinViewModel<LedgerTurnOnVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    LedgerTurnOnView(state)
}

@Serializable
data object LedgerTurnOnArgs
