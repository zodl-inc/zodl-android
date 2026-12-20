package co.electriccoin.zcash.ui.screen.accountlist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun AccountListScreen() {
    val viewModel = koinViewModel<AccountListVM>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    AccountListView(state)
}

@Serializable
object AccountListArgs
