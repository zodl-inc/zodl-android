package co.electriccoin.zcash.ui.screen.more

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
internal fun MoreScreen() {
    val vm = koinViewModel<MoreVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    MoreView(state = state)
}

@Serializable
data object MoreArgs
