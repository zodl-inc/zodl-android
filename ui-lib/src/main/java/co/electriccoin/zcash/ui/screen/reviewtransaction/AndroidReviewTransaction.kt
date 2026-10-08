package co.electriccoin.zcash.ui.screen.reviewtransaction

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import org.koin.androidx.compose.koinViewModel

@Composable
fun AndroidReviewTransaction() {
    val vm = koinViewModel<ReviewTransactionVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state?.back)
    state?.let { ReviewTransactionView(it) }
}
