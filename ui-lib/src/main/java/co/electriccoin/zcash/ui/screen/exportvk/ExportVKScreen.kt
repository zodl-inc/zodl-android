package co.electriccoin.zcash.ui.screen.exportvk

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun ExportVKScreen() {
    val vm = koinViewModel<ExportVKVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state?.back)
    state?.let { ExportVKView(state = it) }
}

@Serializable
data object ExportVKArgs
