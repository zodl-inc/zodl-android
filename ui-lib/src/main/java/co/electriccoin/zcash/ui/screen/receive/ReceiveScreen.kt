@file:Suppress("ktlint:standard:filename")

package co.electriccoin.zcash.ui.screen.receive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.di.koinActivityViewModel
import co.electriccoin.zcash.ui.common.appbar.ZashiTopAppBarVM
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable

@Composable
internal fun ReceiveScreen() {
    val receiveVM = koinActivityViewModel<ReceiveVM>()
    val state by receiveVM.state.collectAsStateWithLifecycle()
    val topAppBarViewModel = koinActivityViewModel<ZashiTopAppBarVM>()
    val appBarState by topAppBarViewModel.state.collectAsStateWithLifecycle()

    ScreenBack(state.back)

    ReceiveView(
        state = state,
        appBarState = appBarState,
    )
}

@Serializable
data object ReceiveArgs
