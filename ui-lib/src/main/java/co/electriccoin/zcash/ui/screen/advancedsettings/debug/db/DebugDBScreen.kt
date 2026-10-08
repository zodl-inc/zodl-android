package co.electriccoin.zcash.ui.screen.advancedsettings.debug.db

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun DebugDBScreen() {
    val vm = koinViewModel<DebugDBVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    DebugDBView(state = state)
}

@Serializable
data object DebugDBArgs
