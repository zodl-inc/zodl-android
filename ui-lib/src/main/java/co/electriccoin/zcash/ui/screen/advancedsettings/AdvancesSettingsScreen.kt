@file:Suppress("ktlint:standard:filename")

package co.electriccoin.zcash.ui.screen.advancedsettings

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
internal fun AdvancedSettingsScreen() {
    val viewModel = koinViewModel<AdvancedSettingsVM>()
    val state = viewModel.state.collectAsStateWithLifecycle().value
    ScreenBack(state.back)
    AdvancedSettings(state = state)
}

@Serializable
data object AdvancedSettingsArgs
