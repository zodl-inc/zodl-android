package co.electriccoin.zcash.ui.screen.ironwood

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import org.koin.androidx.compose.koinViewModel

@Composable
fun IronwoodAnnouncementScreen() {
    val vm = koinViewModel<IronwoodAnnouncementVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    IronwoodAnnouncementView(state = state)
}
