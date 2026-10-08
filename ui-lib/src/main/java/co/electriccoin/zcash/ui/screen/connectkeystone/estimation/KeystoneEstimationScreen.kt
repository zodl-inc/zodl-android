package co.electriccoin.zcash.ui.screen.connectkeystone.estimation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import co.electriccoin.zcash.ui.screen.common.EstimatedBlockHeightView
import co.electriccoin.zcash.ui.screen.common.LceRenderer
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun KeystoneFirstTransactionEstimationScreen(args: KeystoneEstimationArgs) {
    val vm = koinViewModel<KeystoneEstimationVM> { parametersOf(args) }
    val state by vm.state.collectAsStateWithLifecycle()
    LceRenderer(state) {
        ScreenBack(it.back)
        EstimatedBlockHeightView(it)
    }
}
