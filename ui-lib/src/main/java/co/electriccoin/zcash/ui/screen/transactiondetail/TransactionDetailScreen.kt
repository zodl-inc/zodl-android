package co.electriccoin.zcash.ui.screen.transactiondetail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.di.koinActivityViewModel
import co.electriccoin.zcash.ui.common.appbar.ZashiTopAppBarVM
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun TransactionDetailScreen(transactionDetailArgs: TransactionDetailArgs) {
    val vm: TransactionDetailVM = koinViewModel { parametersOf(transactionDetailArgs) }
    val mainTopAppBarVM = koinActivityViewModel<ZashiTopAppBarVM>()
    val mainAppBarState by mainTopAppBarVM.state.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    TransactionDetailView(state = state, mainAppBarState = mainAppBarState)
}

@Serializable
data class TransactionDetailArgs(
    val transactionId: String
)
