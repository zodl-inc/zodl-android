package co.electriccoin.zcash.ui.screen.swap.orconfirmation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import co.electriccoin.zcash.ui.screen.error.DialogView
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun ORSwapConfirmationScreen() {
    val vm = koinViewModel<ORSwapConfirmationVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    val dialogState by vm.dialogState.collectAsStateWithLifecycle()
    ScreenBack(state?.back)
    state?.let { ORSwapConfirmationView(it) }
    dialogState?.let { DialogView(state = it) }
}

@Serializable
data object ORSwapConfirmationArgs
