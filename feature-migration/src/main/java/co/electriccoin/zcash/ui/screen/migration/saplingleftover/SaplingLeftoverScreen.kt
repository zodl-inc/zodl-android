package co.electriccoin.zcash.ui.screen.migration.saplingleftover

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.component.CircularScreenProgressIndicator
import co.electriccoin.zcash.ui.design.util.ScreenBack
import co.electriccoin.zcash.ui.screen.common.LceRenderer
import co.electriccoin.zcash.ui.screen.migration.complete.MigrationCompleteView
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun SaplingLeftoverScreen(args: SaplingLeftoverArgs) {
    val vm = koinViewModel<SaplingLeftoverVM> { parametersOf(args) }
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state.content?.back)
    LceRenderer(
        state = state,
        loading = { isLoading -> if (isLoading && state.content == null) CircularScreenProgressIndicator() },
    ) { MigrationCompleteView(it) }
}

/**
 * Opens the choice between locking and moving one Zodl account's Sapling leftover. [accountKeyId] is the account's
 * `sdkAccount.accountUuid.toStorageKeyId()`.
 */
@Serializable
internal data class SaplingLeftoverArgs(
    val accountKeyId: String
)
