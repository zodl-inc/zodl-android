package co.electriccoin.zcash.ui.screen.home.backup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun AndroidWalletBackupDetail(args: WalletBackupDetail) {
    val viewModel = koinViewModel<WalletBackupDetailViewModel> { parametersOf(args) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    WalletBackupDetailView(state = state)
}

@Serializable
data class WalletBackupDetail(
    val isOpenedFromSeedBackupInfo: Boolean
)
