package co.electriccoin.zcash.ui.screen.voting.proposaldetail

import androidx.compose.runtime.Immutable
import co.electriccoin.zcash.ui.common.model.voting.VoteOptionDisplayColor
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.voting.proposaldetail.bottomsheet.PollEndedSheetState

@Immutable
data class VoteProposalDetailState(
    val positionLabel: StringResource,
    val title: StringResource,
    val description: StringResource,
    val forumUrl: String?,
    val options: List<VoteVoteOptionRowState>,
    val isLocked: Boolean,
    val isEditingFromReview: Boolean,
    val unansweredSheet: ZashiConfirmationState?,
    val pollEndedSheet: PollEndedSheetState?,
    val unverifiedPollWarningSheet: ZashiConfirmationState?,
    val back: BackNavigation,
    val onNext: () -> Unit,
    val onViewMore: () -> Unit,
    val onForumClick: () -> Unit,
) {
    companion object {
        val preview =
            VoteProposalDetailState(
                positionLabel = stringRes("1 of 2"),
                title = stringRes("Proposal A — Privacy tooling"),
                description = stringRes("Fund development of privacy tooling for the Zcash ecosystem."),
                forumUrl = null,
                options = listOf(VoteVoteOptionRowState.preview),
                isLocked = false,
                isEditingFromReview = false,
                unansweredSheet = null,
                pollEndedSheet = null,
                unverifiedPollWarningSheet = null,
                back = BackNavigation.PredictiveBack {},
                onNext = {},
                onViewMore = {},
                onForumClick = {},
            )
    }
}

@Immutable
data class VoteVoteOptionRowState(
    val index: Int,
    val label: StringResource,
    val description: StringResource?,
    val color: VoteOptionDisplayColor,
    val isSelected: Boolean,
    val isLocked: Boolean,
    val onSelect: () -> Unit,
) {
    companion object {
        val preview =
            VoteVoteOptionRowState(
                index = 0,
                label = stringRes("Yes"),
                description = null,
                color = VoteOptionDisplayColor.SUPPORT,
                isSelected = false,
                isLocked = false,
                onSelect = {},
            )
    }
}
