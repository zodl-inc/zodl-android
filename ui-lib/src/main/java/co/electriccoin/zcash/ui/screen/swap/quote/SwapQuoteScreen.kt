package co.electriccoin.zcash.ui.screen.swap.quote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationBottomSheet
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun SwapQuoteScreen() {
    val vm = koinViewModel<SwapQuoteVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    SwapQuoteView(state)
    val tpqSpendingWarning by vm.tpqSpendingWarning.collectAsStateWithLifecycle()
    ZashiConfirmationBottomSheet(tpqSpendingWarning)
}

@Serializable
data object SwapQuoteArgs
