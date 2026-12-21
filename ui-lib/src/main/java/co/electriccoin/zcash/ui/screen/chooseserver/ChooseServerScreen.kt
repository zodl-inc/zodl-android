@file:Suppress("ktlint:standard:filename")

package co.electriccoin.zcash.ui.screen.chooseserver

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
internal fun ChooseServerScreen() {
    val vm = koinViewModel<ChooseServerVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state?.back)
    ChooseServerView(state = state)
}

@Serializable
data object ChooseServerArgs
