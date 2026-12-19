package co.electriccoin.zcash.ui.screen.restore.estimation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.common.compose.SecureScreen
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun RestoreEstimationScreen(args: RestoreEstimationArgs) {
    val vm = koinViewModel<RestoreEstimationVM> { parametersOf(args) }
    val state by vm.state.collectAsStateWithLifecycle()
    SecureScreen()
    ScreenBack(state.back)
    co.electriccoin.zcash.ui.screen.common
        .EstimatedBlockHeightView(state)
}

@Serializable
data class RestoreEstimationArgs(
    val seed: String,
    val blockHeight: Long
)
