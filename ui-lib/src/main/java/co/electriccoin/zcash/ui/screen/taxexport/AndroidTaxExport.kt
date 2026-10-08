package co.electriccoin.zcash.ui.screen.taxexport

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import org.koin.androidx.compose.koinViewModel

@Composable
fun AndroidTaxExport() {
    val viewModel = koinViewModel<TaxExportViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    ScreenBack(state.back)
    TaxExportView(
        state = state,
    )
}
