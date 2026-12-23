package co.electriccoin.zcash.ui.screen.restore.length

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.common.compose.SecureScreen
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun RestoreLengthScreen() {
    val vm = koinViewModel<RestoreLengthVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    SecureScreen()
    ScreenBack(state.back)
    RestoreLengthView(state)
    DisposableEffect(vm) {
        onDispose { vm.onHidden() }
    }
}

@Serializable
data object RestoreLengthArgs
