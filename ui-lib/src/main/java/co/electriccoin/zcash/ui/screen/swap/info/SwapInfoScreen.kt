package co.electriccoin.zcash.ui.screen.swap.info

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.BackNavigation
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun SwapInfoScreen() {
    val vm = koinViewModel<SwapInfoVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    SwapInfoView(state)
}

@Serializable
data object SwapInfoArgs
