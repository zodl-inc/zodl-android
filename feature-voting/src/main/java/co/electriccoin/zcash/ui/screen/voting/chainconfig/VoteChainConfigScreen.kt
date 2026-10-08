package co.electriccoin.zcash.ui.screen.voting.chainconfig

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun VoteChainConfigScreen() {
    val vm = koinViewModel<VoteChainConfigVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state?.back)
    VoteChainConfigView(state)
}

@Serializable
data object VoteChainConfigArgs
