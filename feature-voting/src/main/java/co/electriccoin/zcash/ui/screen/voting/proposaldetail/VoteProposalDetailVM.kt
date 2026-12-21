package co.electriccoin.zcash.ui.screen.voting.proposaldetail

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.component.error
import co.electriccoin.zcash.ui.common.model.LceState
import co.electriccoin.zcash.ui.common.model.stateIn
import co.electriccoin.zcash.ui.common.model.voting.Proposal
import co.electriccoin.zcash.ui.common.model.voting.SessionStatus
import co.electriccoin.zcash.ui.common.model.voting.VotingRound
import co.electriccoin.zcash.ui.common.model.voting.displayColor
import co.electriccoin.zcash.ui.common.repository.ConfigurationRepository
import co.electriccoin.zcash.ui.common.repository.VotingApiRepository
import co.electriccoin.zcash.ui.common.repository.VotingChainConfigRepository
import co.electriccoin.zcash.ui.common.repository.VotingRecoveryRepository
import co.electriccoin.zcash.ui.common.repository.VotingSessionStore
import co.electriccoin.zcash.ui.common.repository.toVotingAccountScopeId
import co.electriccoin.zcash.ui.common.usecase.ObserveSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.PrecomputeVotingSnapshotBundlesUseCase
import co.electriccoin.zcash.ui.common.usecase.WarmVotingPirProofsUseCase
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationState
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationStyle
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.ExternalUrl
import co.electriccoin.zcash.ui.screen.voting.coinholderpolling.VoteCoinholderPollingArgs
import co.electriccoin.zcash.ui.screen.voting.isDefaultVotingConfig
import co.electriccoin.zcash.ui.screen.voting.polldescription.VotePollDescriptionArgs
import co.electriccoin.zcash.ui.screen.voting.proposaldetail.bottomsheet.PollEndedSheetState
import co.electriccoin.zcash.ui.screen.voting.proposallist.VoteProposalListArgs
import co.electriccoin.zcash.ui.screen.voting.proposallist.VoteProposalListMode
import co.electriccoin.zcash.ui.screen.voting.results.VoteResultsArgs
import co.electriccoin.zcash.ui.screen.voting.tallying.VoteTallyingArgs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class VoteProposalDetailVM(
    private val args: VoteProposalDetailArgs,
    votingApiRepository: VotingApiRepository,
    private val configurationRepository: ConfigurationRepository,
    private val votingChainConfigRepository: VotingChainConfigRepository,
    private val votingRecoveryRepository: VotingRecoveryRepository,
    private val votingSessionStore: VotingSessionStore,
    private val navigationRouter: NavigationRouter,
    private val warmVotingPirProofs: WarmVotingPirProofsUseCase,
    private val precomputeVotingSnapshotBundles: PrecomputeVotingSnapshotBundlesUseCase,
    observeSelectedWalletAccount: ObserveSelectedWalletAccountUseCase,
) : ViewModel() {
    private val dismissUnverifiedPollWarningBack = BackNavigation.PredictiveBack(::dismissUnverifiedPollWarning)

    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    /** Back of the poll ended sheet, which leaves the whole screen. */
    private val closePollEndedSheetBack = BackNavigation.PredictiveBack(::onPollEndedClose)

    private val isPollEndedSheetClosed = MutableStateFlow(false)
    private val unansweredSheet = MutableStateFlow<ZashiConfirmationState?>(null)
    private val unverifiedPollWarningSheet = MutableStateFlow<ZashiConfirmationState?>(null)
    private val selectedAccountUuid: Flow<String> =
        observeSelectedWalletAccount
            .require()
            .map { account -> account.sdkAccount.accountUuid.toVotingAccountScopeId() }

    init {
        // Mirrors Vizor's proposal-detail
        // screen-init PIR warm-up (voting_proposal_detail_screen.dart:93). Fire-and-forget,
        // deduped inside VotingProofPrecomputeRepository -- never blocks or fails this screen.
        viewModelScope.launch { warmVotingPirProofs() }
        // Snapshot-bundle precompute mirrors Vizor's eligibility-gated trigger
        // (voting_proposal_detail_screen.dart:444-473, "gated on eligibility confirmed"). Reaching
        // this screen non-read-only means the proposal list's PrepareVotingRoundUseCase gate
        // (VOTING mode) already confirmed eligibility; a read-only visit (VOTED, or REVIEW opened
        // from an already-submitted round) has nothing left to precompute for.
        if (!args.isReadOnly) {
            viewModelScope.launch { precomputeVotingSnapshotBundles(args.roundId) }
        }
    }

    val state: StateFlow<LceState<VoteProposalDetailState>> =
        combine(
            votingApiRepository.snapshot,
            votingSessionStore.state,
            selectedAccountUuid,
            unansweredSheet,
            unverifiedPollWarningSheet,
        ) { apiSnapshot, sessionState, accountUuid, unansweredSheetState, unverifiedSheet ->
            apiSnapshot.rounds
                .firstOrNull { it.id == args.roundId }
                ?.let { round ->
                    createState(
                        round = round,
                        drafts = sessionState.draftVotesFor(accountUuid, args.roundId),
                        accountUuid = accountUuid,
                        unansweredSheetState = unansweredSheetState,
                        unverifiedSheet = unverifiedSheet
                    )
                }
        }.combine(isPollEndedSheetClosed) { content, isClosed ->
            LceState(
                content = if (isClosed) content?.copy(pollEndedSheet = null) else content,
                isLoading = content == null
            )
        }.stateIn(this)

    private fun createState(
        round: VotingRound,
        drafts: Map<Int, Int>,
        accountUuid: String,
        unansweredSheetState: ZashiConfirmationState?,
        unverifiedSheet: ZashiConfirmationState?,
    ): VoteProposalDetailState {
        val proposals = round.proposals
        val requestedIndex = proposals.indexOfFirst { it.id == args.proposalId }
        val proposalIndex = requestedIndex.takeIf { it >= 0 } ?: 0
        val proposal = proposals.getOrElse(proposalIndex) { proposals.first() }
        val position = proposalIndex + 1
        val selectedOptionId = drafts[proposal.id]
        val pollEnded = round.status != SessionStatus.ACTIVE

        return VoteProposalDetailState(
            positionLabel = stringRes(R.string.coinVote_proposalDetail_position, position, proposals.size),
            title = stringRes(proposal.title),
            description = stringRes(proposal.description),
            forumUrl = proposal.forumUrl,
            options = buildOptions(proposal, selectedOptionId, accountUuid, args.isReadOnly || pollEnded),
            isLocked = args.isReadOnly || pollEnded,
            isEditingFromReview = args.isEditingFromReview,
            unansweredSheet = unansweredSheetState?.takeIf { !pollEnded },
            pollEndedSheet =
                PollEndedSheetState
                    .create(
                        onViewResults = { onPollEndedViewResults(round) },
                        back = closePollEndedSheetBack,
                    ).takeIf { pollEnded && !args.isReadOnly },
            unverifiedPollWarningSheet = unverifiedSheet,
            back = predictiveBack,
            onNext = { onNext(proposals, proposalIndex, drafts, accountUuid, round) },
            onViewMore = {
                navigationRouter.forward(
                    VotePollDescriptionArgs(
                        title = proposal.title,
                        description = proposal.description,
                        discussionUrl = proposal.forumUrl
                    )
                )
            },
            onForumClick = {
                proposal.forumUrl?.let { navigationRouter.forward(ExternalUrl(it)) }
            },
        )
    }

    private fun buildOptions(
        proposal: Proposal,
        selectedOptionId: Int?,
        accountUuid: String,
        isReadOnly: Boolean
    ): List<VoteVoteOptionRowState> {
        val options = proposal.options

        return options.map { option ->
            VoteVoteOptionRowState(
                index = option.id,
                label = stringRes(option.label),
                description = option.description?.let { stringRes(it) },
                color = option.displayColor(),
                isSelected = selectedOptionId == option.id,
                isLocked = isReadOnly,
                onSelect = {
                    votingSessionStore.toggleDraftVote(
                        accountUuid = accountUuid,
                        roundId = args.roundId,
                        proposalId = proposal.id,
                        optionId = option.id
                    )
                    persistDraftsForCurrentRound(accountUuid)
                },
            )
        }
    }

    private fun onBack() = navigationRouter.back()

    private fun onPollEndedClose() {
        isPollEndedSheetClosed.value = true
        onBack()
    }

    private fun onNext(
        proposals: List<Proposal>,
        currentIndex: Int,
        drafts: Map<Int, Int>,
        accountUuid: String,
        round: VotingRound,
    ) {
        if (args.isEditingFromReview) {
            navigationRouter.backTo(VoteProposalListArgs::class)
            return
        }

        val isLast = currentIndex == proposals.lastIndex
        if (!isLast) {
            val nextProposal = proposals[currentIndex + 1]
            navigationRouter.replace(
                VoteProposalDetailArgs(
                    proposalId = nextProposal.id,
                    roundId = args.roundId,
                    isEditingFromReview = args.isEditingFromReview,
                    isReadOnly = args.isReadOnly,
                )
            )
            return
        }

        val allDrafted = proposals.all { drafts.containsKey(it.id) }
        if (allDrafted) {
            navigationRouter.replace(
                VoteProposalListArgs(
                    roundId = args.roundId,
                    mode = VoteProposalListMode.REVIEW
                )
            )
        } else {
            val unansweredCount = proposals.count { !drafts.containsKey(it.id) }
            unansweredSheet.value =
                if (drafts.isEmpty()) {
                    buildNoChoicesSheet()
                } else {
                    buildUnansweredSheet(unansweredCount, accountUuid, round)
                }
        }
    }

    private fun onConfirmUnanswered(
        accountUuid: String,
        round: VotingRound
    ) {
        unansweredSheet.value = null
        persistDraftsForCurrentRound(accountUuid)
        navigationRouter.replace(
            VoteProposalListArgs(
                roundId = round.id,
                mode = VoteProposalListMode.REVIEW
            )
        )
    }

    /**
     * Mirrors iOS `Self.persistDrafts(...)` calls in `VotingStore+Submission.swift:15,24` and
     * `VotingStore+Navigation.swift:447,492`: every draft mutation snapshots the current
     * draft state to durable storage so a process kill on the proposal list (before the user
     * reaches `VoteConfirmSubmissionVM.persistDraftChoices`) doesn't lose taps.
     *
     * Reads the post-mutation snapshot from the in-memory session store (the toggle/abstain
     * call that preceded this is synchronous), then issues a fire-and-forget write through
     * the recovery repository. Failures are logged and swallowed: the in-memory state stays
     * consistent and the next mutation will retry.
     */
    private fun persistDraftsForCurrentRound(accountUuid: String) {
        if (args.roundId.isEmpty()) return
        val snapshot =
            votingSessionStore.state.value
                .draftVotesFor(accountUuid = accountUuid, roundId = args.roundId)
        viewModelScope.launch {
            try {
                votingRecoveryRepository.storeDraftChoices(
                    accountUuid = accountUuid,
                    roundId = args.roundId,
                    draftChoices = snapshot
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                Log.e(
                    "VoteProposalDetail",
                    "Failed to persist draft votes for ${args.roundId}",
                    throwable
                )
            }
        }
    }

    private fun navigateToRoundOutcome(round: VotingRound) {
        when (round.status) {
            SessionStatus.TALLYING -> {
                navigationRouter.backToAndForward(
                    VoteCoinholderPollingArgs::class,
                    VoteTallyingArgs(roundIdHex = round.id)
                )
            }

            else -> {
                navigationRouter.backToAndForward(
                    VoteCoinholderPollingArgs::class,
                    VoteResultsArgs(roundIdHex = round.id)
                )
            }
        }
    }

    private fun onPollEndedViewResults(round: VotingRound) {
        if (!isOnDefaultConfig()) {
            unverifiedPollWarningSheet.value = buildUnverifiedPollWarningSheet(round)
            return
        }
        navigateToRoundOutcome(round)
    }

    private fun isOnDefaultConfig(): Boolean =
        isDefaultVotingConfig(
            chainConfig = votingChainConfigRepository.state.value,
            configuration = configurationRepository.configurationFlow.value
        )

    private fun buildUnansweredSheet(
        unansweredCount: Int,
        accountUuid: String,
        round: VotingRound,
    ) = ZashiConfirmationState.error(
        title = stringRes(R.string.coinVote_proposalDetail_unansweredTitle),
        message =
            if (unansweredCount == 1) {
                stringRes(R.string.coinVote_proposalDetail_skippedMessageSingle)
            } else {
                stringRes(R.string.coinVote_proposalDetail_skippedMessageMultiple, unansweredCount)
            },
        primaryText = stringRes(R.string.coinVote_common_confirm),
        secondaryText = stringRes(R.string.coinVote_common_goBack),
        primaryStyle = ButtonStyle.PRIMARY,
        secondaryStyle = ButtonStyle.TERTIARY,
        onPrimary = { onConfirmUnanswered(accountUuid, round) },
        onSecondary = {
            unansweredSheet.value = null
            onBack()
        },
        back = BackNavigation.PredictiveBack { unansweredSheet.value = null },
    )

    private fun buildNoChoicesSheet() =
        ZashiConfirmationState.error(
            title = stringRes(R.string.coinVote_proposalDetail_unansweredTitle),
            message = stringRes(R.string.vote_proposal_detail_no_choices_message),
            primaryText = stringRes(R.string.coinVote_common_dismiss),
            secondaryText = null,
            primaryStyle = ButtonStyle.PRIMARY,
            onPrimary = { unansweredSheet.value = null },
            back = BackNavigation.PredictiveBack { unansweredSheet.value = null },
        )

    private fun buildUnverifiedPollWarningSheet(round: VotingRound) =
        ZashiConfirmationState(
            icon = R.drawable.ic_alert_circle,
            title = stringRes(R.string.coinVote_votingView_unverifiedPollTitle),
            message = stringRes(R.string.coinVote_votingView_unverifiedPollMessage),
            primaryAction =
                ButtonState(
                    text = stringRes(R.string.coinVote_common_goBack),
                    style = ButtonStyle.PRIMARY,
                    onClick = ::dismissUnverifiedPollWarning
                ),
            secondaryAction =
                ButtonState(
                    text = stringRes(R.string.coinVote_pollsList_unverifiedSheetProceed),
                    style = ButtonStyle.SECONDARY,
                    onClick = { proceedFromUnverifiedPollWarning(round) }
                ),
            back = dismissUnverifiedPollWarningBack,
            style = ZashiConfirmationStyle.UNVERIFIED_POLL_WARNING
        )

    private fun proceedFromUnverifiedPollWarning(round: VotingRound) {
        unverifiedPollWarningSheet.value = null
        navigateToRoundOutcome(round)
    }

    private fun dismissUnverifiedPollWarning() {
        unverifiedPollWarningSheet.value = null
    }
}
