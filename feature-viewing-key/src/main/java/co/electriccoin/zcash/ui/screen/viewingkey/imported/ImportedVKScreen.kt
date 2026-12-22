package co.electriccoin.zcash.ui.screen.viewingkey.imported

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
internal fun ImportedVKScreen() {
    val vm = koinViewModel<ImportedVKVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    ImportedVKView(state)
}

/** The import success screen. */
@Serializable
internal data object ImportedVKArgs
