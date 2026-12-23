package co.electriccoin.zcash.ui.screen.transactionprogress

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun TransactionProgressScreen(args: TransactionProgressArgs) {
    val vm = koinViewModel<TransactionProgressVM> { parametersOf(args) }
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state?.back ?: vm.loadingBack)
    state?.let { TransactionProgressView(it) }
}

@Serializable
data object TransactionProgressArgs
