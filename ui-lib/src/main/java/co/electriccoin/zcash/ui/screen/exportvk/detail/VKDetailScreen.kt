package co.electriccoin.zcash.ui.screen.exportvk.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.common.model.VKType
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun VKDetailScreen(args: VKDetailArgs) {
    val vm = koinViewModel<VKDetailVM> { parametersOf(args) }
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state?.back)
    state?.let { VKDetailView(state = it) }
}

@Serializable
data class VKDetailArgs(
    val type: VKType
)
