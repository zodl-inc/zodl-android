package co.electriccoin.zcash.ui.screen.deletewallet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import co.electriccoin.zcash.ui.screen.common.LceRenderer
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
internal fun ResetZashiScreen() {
    val vm = koinViewModel<ResetZashiVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    LceRenderer(state) {
        ScreenBack(it.back)
        ResetZashiView(it)
    }
}

@Serializable
data object ResetZashiArgs
