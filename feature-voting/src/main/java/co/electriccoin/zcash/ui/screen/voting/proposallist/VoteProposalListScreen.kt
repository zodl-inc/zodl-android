package co.electriccoin.zcash.ui.screen.voting.proposallist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationBottomSheet
import co.electriccoin.zcash.ui.design.util.ScreenBack
import co.electriccoin.zcash.ui.screen.common.LceRenderer
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun VoteProposalListScreen(args: VoteProposalListArgs) {
    val vm = koinViewModel<VoteProposalListVM> { parametersOf(args) }
    val state by vm.state.collectAsStateWithLifecycle()
    val ineligibleSheet by vm.ineligibleSheet.collectAsStateWithLifecycle()
    val walletSyncingSheet by vm.walletSyncingSheet.collectAsStateWithLifecycle()
    ZashiConfirmationBottomSheet(state = ineligibleSheet)
    ZashiConfirmationBottomSheet(state = walletSyncingSheet)
    LceRenderer(state = state) {
        ScreenBack(it.back)
        if (state.isLoading && it.proposals == null) {
            VoteProposalListLoadingView(it)
        } else {
            VoteProposalListView(it)
        }
    }
}

@Serializable
data class VoteProposalListArgs(
    val roundId: String = "",
    val mode: VoteProposalListMode = VoteProposalListMode.VOTING,
)
