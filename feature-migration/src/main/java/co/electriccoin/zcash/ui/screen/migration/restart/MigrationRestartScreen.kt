package co.electriccoin.zcash.ui.screen.migration.restart

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import co.electriccoin.zcash.ui.screen.common.LceRenderer
import org.koin.androidx.compose.koinViewModel

@Composable
fun MigrationRestartScreen() {
    val vm = koinViewModel<MigrationRestartVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    LceRenderer(state) { s ->
        ScreenBack(s.back)
        MigrationRestartView(s)
    }
}
