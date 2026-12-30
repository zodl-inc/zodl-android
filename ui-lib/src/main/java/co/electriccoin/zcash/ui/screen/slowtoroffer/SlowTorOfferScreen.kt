package co.electriccoin.zcash.ui.screen.slowtoroffer

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlowTorOfferScreen() {
    val vm = koinViewModel<SlowTorOfferVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    SlowTorOfferView(state)
}
