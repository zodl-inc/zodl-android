package co.electriccoin.zcash.ui.screen.resync.estimation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.common.compose.SecureScreen
import co.electriccoin.zcash.ui.design.util.ScreenBack
import co.electriccoin.zcash.ui.screen.common.EstimatedBlockHeightView
import co.electriccoin.zcash.ui.screen.common.LceRenderer
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun ResyncEstimationScreen(args: ResyncEstimationArgs) {
    val vm = koinViewModel<ResyncEstimationVM> { parametersOf(args) }
    val state by vm.state.collectAsStateWithLifecycle()
    SecureScreen()
    LceRenderer(state) {
        ScreenBack(it.back)
        EstimatedBlockHeightView(it)
    }
}

@Serializable
data class ResyncEstimationArgs(
    val uuid: String,
    val blockHeight: Long
)
