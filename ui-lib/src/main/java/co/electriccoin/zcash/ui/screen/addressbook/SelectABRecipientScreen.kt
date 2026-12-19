package co.electriccoin.zcash.ui.screen.addressbook

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun SelectABRecipientScreen() {
    val viewModel = koinViewModel<SelectABRecipientVM>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    AddressBookView(state = state)
}

@Serializable
data object SelectABRecipientArgs
