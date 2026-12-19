package co.electriccoin.zcash.ui.screen.swap.detail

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
fun SwapDetailScreen(args: SwapDetailArgs) {
    val vm = koinViewModel<SwapDetailVM> { parametersOf(args) }
    val topAppBarViewModel = koinActivityViewModel<ZashiTopAppBarVM>()
    val appBarState by topAppBarViewModel.state.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state?.back)
    state?.let { SwapDetailView(it, appBarState) }
}

/**
 * @param swapKey the [co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata.swapKey] of the swap
 * shown: the deposit address of a NEAR swap, the deposit transaction id of a swap to a shared deposit address.
 */
@Serializable
data class SwapDetailArgs(
    val swapKey: String
)
