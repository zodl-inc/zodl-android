package co.electriccoin.zcash.ui.screen.editaccount

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun EditAccountScreen(args: EditAccountArgs) {
    val vm = koinViewModel<EditAccountVM> { parametersOf(args) }
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state?.back)
    state?.let { EditAccountView(it) }
}
