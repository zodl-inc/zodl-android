@file:Suppress("ktlint:standard:filename")

package co.electriccoin.zcash.ui.screen.feedback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.component.AppAlertDialog
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
internal fun FeedbackScreen() {
    val vm = koinViewModel<FeedbackVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    val dialogState by vm.dialogState.collectAsStateWithLifecycle()
    ScreenBack(state?.back)
    state?.let { FeedbackView(state = it) }
    dialogState?.let { AppAlertDialog(state = it) }
}

@Serializable
data object FeedbackArgs
