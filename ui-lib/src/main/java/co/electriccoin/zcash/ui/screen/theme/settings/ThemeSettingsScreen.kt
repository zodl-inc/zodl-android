package co.electriccoin.zcash.ui.screen.theme.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun ThemeSettingsScreen() {
    val vm = koinViewModel<ThemeSettingsVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state?.back)
    state?.let { ThemeSettingsView(state = it) }
}

@Serializable
data object ThemeSettingsArgs
