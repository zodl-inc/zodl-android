package co.electriccoin.zcash.ui.screen.home.reporting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun AndroidCrashReportOptIn() {
    val viewModel = koinViewModel<CrashReportOptInViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    CrashReportOptInView(state = state)
}

@Serializable
object CrashReportOptIn
