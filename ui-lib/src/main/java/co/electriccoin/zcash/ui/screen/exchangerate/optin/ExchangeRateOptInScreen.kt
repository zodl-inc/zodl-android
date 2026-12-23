package co.electriccoin.zcash.ui.screen.exchangerate.optin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun ExchangeRateOptInScreen() {
    val vm = koinViewModel<ExchangeRateOptInVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state?.back)
    state?.let { ExchangeRateOptInView(state = it) }
}

@Serializable
object ExchangeRateOptInArgs
