package co.electriccoin.zcash.ui.screen.restore.seed

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.common.compose.SecureScreen
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun RestoreSeedScreen(args: RestoreSeedArgs) {
    val vm = koinViewModel<RestoreSeedVM> { parametersOf(args) }
    val state by vm.state.collectAsStateWithLifecycle()
    val suggestionsState = vm.suggestionsState.collectAsStateWithLifecycle().value
    SecureScreen()
    ScreenBack(state?.back)
    if (state != null && suggestionsState != null) {
        state?.let { RestoreSeedView(it, suggestionsState) }
    }
}

@Serializable
data class RestoreSeedArgs(
    val wordCount: Int
)
