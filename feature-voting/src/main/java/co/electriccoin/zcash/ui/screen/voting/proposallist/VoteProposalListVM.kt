package co.electriccoin.zcash.ui.screen.voting.proposallist

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.component.error
import co.electriccoin.zcash.ui.common.model.LceError
import co.electriccoin.zcash.ui.common.model.LceState
import co.electriccoin.zcash.ui.common.model.stateIn
import co.electriccoin.zcash.ui.common.model.voting.Proposal
import co.electriccoin.zcash.ui.common.model.voting.SessionStatus
import co.electriccoin.zcash.ui.common.model.voting.VotingRound
import co.electriccoin.zcash.ui.common.model.voting.VotingRoundPreparationResult
import co.electriccoin.zcash.ui.common.model.voting.VotingSubmissionRecoverableException
import co.electriccoin.zcash.ui.common.model.voting.voteBadgeInfo
import co.electriccoin.zcash.ui.common.provider.GetVersionInfoProvider
import co.electriccoin.zcash.ui.common.repository.VotingApiRepository
import co.electriccoin.zcash.ui.common.repository.VotingRecoveryRepository
import co.electriccoin.zcash.ui.common.repository.VotingRecoverySnapshot
import co.electriccoin.zcash.ui.common.repository.VotingSessionStore
import co.electriccoin.zcash.ui.common.repository.effectiveChoices
import co.electriccoin.zcash.ui.common.repository.toVotingAccountScopeId
import co.electriccoin.zcash.ui.common.usecase.ObserveSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.PrecomputeVotingSnapshotBundlesUseCase
import co.electriccoin.zcash.ui.common.usecase.PrepareVotingRoundUseCase
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.voting.ZATOSHI_PER_ZEC
import co.electriccoin.zcash.ui.screen.voting.coinholderpolling.VoteCoinholderPollingArgs
import co.electriccoin.zcash.ui.screen.voting.confirmsubmission.VoteConfirmSubmissionArgs
import co.electriccoin.zcash.ui.screen.voting.polldescription.VotePollDescriptionArgs
import co.electriccoin.zcash.ui.screen.voting.proposaldetail.VoteProposalDetailArgs
import co.electriccoin.zcash.ui.screen.voting.votingerror.VotingErrorMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import co.electriccoin.zcash.ui.common.model.voting.VoteIneligibilityReason as ModelVoteIneligibilityReason

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class VoteProposalListVM(
    private val votingSessionStore: VotingSessionStore,
    private val args: VoteProposalListArgs,
    private val votingApiRepository: VotingApiRepository,
    private val votingRecoveryRepository: VotingRecoveryRepository,
    private val prepareVotingRound: PrepareVotingRoundUseCase,
    private val precomputeVotingSnapshotBundles: PrecomputeVotingSnapshotBundlesUseCase,
    private val navigationRouter: NavigationRouter,
    private val getVersionInfo: GetVersionInfoProvider,
    observeSelectedWalletAccount: ObserveSelectedWalletAccountUseCase,
) : ViewModel() {
    private val dismissIneligibleErrorSheetBack = BackNavigation.PredictiveBack(::dismissIneligibleErrorSheet)

    private val dismissPreparationErrorSheetBack = BackNavigation.PredictiveBack(::dismissPreparationErrorSheet)

    private val dismissWalletSyncingSheetBack = BackNavigation.PredictiveBack(::dismissWalletSyncingSheet)

    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val preparationErrorSheet = MutableStateFlow<ZashiConfirmationState?>(null)
    val ineligibleSheet = MutableStateFlow<ZashiConfirmationState?>(null)
    val walletSyncingSheet = MutableStateFlow<ZashiConfirmationState?>(null)
    private var preparationJob: Job? = null

    /**
     * Mirrors iOS `startActiveRoundPipeline` (`VotingStore+Session.swift:190-301`): the
     * proposal list never mounts visible content until the eligibility ladder
     * (sync gate → notes → smart-bundling → balance gate) resolves to `Ready`.
     *
     * Android still mounts the screen up-front (we route to it from
     * `VoteCoinholderPollingVM.openRound` before running `PrepareVotingRoundUseCase`),
     * but we hold the existing shimmer-loading view until prep returns `Ready`. When
     * prep returns `WalletSyncing` or `Ineligible`, navigation forwards away and the
     * shimmer is what the user sees during the brief transition. Either way the
     * user never sees the proposal list flicker into a content frame before being
     * routed elsewhere — closing parity gap G10.
     *
     * For non-VOTING modes (VOTED / REVIEW) prep is skipped (see [prepareForVoting]),
     * so the gate starts in [PreparationGate.READY] and content renders immediately.
     */
    private val preparationGate =
        MutableStateFlow(
            if (args.mode == VoteProposalListMode.VOTING && args.roundId.isNotEmpty()) {
                PreparationGate.PREPARING
            } else {
                PreparationGate.READY
            }
        )

    init {
        prepareForVoting()
        // Mirrors Vizor's review-screen entry
        // snapshot-bundle precompute (voting_review_screen.dart:137-169), the same
        // eligibility-gated trigger as VoteProposalDetailVM's. REVIEW is only reachable after the
        // VOTING flow's PrepareVotingRoundUseCase gate above already confirmed eligibility for
        // this round, so no extra gating is needed here beyond the mode check itself.
        // Fire-and-forget, deduped inside VotingProofPrecomputeRepository.
        if (args.mode == VoteProposalListMode.REVIEW && args.roundId.isNotEmpty()) {
            viewModelScope.launch { precomputeVotingSnapshotBundles(args.roundId) }
        }
    }

    private val selectedAccountUuid: Flow<String> =
        observeSelectedWalletAccount
            .require()
            .map { account -> account.sdkAccount.accountUuid.toVotingAccountScopeId() }

    private val recoveryFlow: Flow<VotingRecoverySnapshot?> =
        selectedAccountUuid.flatMapLatest { accountUuid ->
            if (args.roundId.isEmpty()) {
                flowOf(null)
            } else {
                votingRecoveryRepository.observe(accountUuid, args.roundId)
            }
        }

    private val initialLoadingState: VoteProposalListState
        get() =
            VoteProposalListState(
                mode = args.mode,
                roundTitle = stringRes(""),
                snapshotHeight = null,
                votedCount = 0,
                totalCount = 0,
                metaLine = null,
                description = null,
                discussionUrl = null,
                onViewMore = null,
                proposals = null,
                ctaButton = null,
                back = predictiveBack,
            )

    val state: StateFlow<LceState<VoteProposalListState>> =
        combine(
            votingApiRepository.snapshot,
            votingSessionStore.state,
            selectedAccountUuid,
            recoveryFlow,
        ) { apiSnapshot, sessionState, accountUuid, recovery ->
            resolveRound(apiSnapshot.rounds)
                ?.let { round ->
                    createState(
                        round = round,
                        drafts = sessionState.draftVotesFor(accountUuid, round.id),
                        recovery = recovery
                    )
                }
        }.let { contentFlow ->
            combine(
                contentFlow,
                preparationErrorSheet,
                ineligibleSheet,
                walletSyncingSheet,
                preparationGate
            ) { content, errorSheet, ineligible, walletSyncing, gate ->
                // Suppress the resolved-list content frame until the eligibility ladder
                // confirms `Ready` (or until prep surfaces a recoverable error sheet — in
                // which case we still want to render the list underneath the sheet so the
                // "Try again" / "Go back" controls have somewhere to live). When the gate
                // is PREPARING, fall through to the loading shimmer so the user never sees
                // the proposal list flash before being routed to WalletSyncing or Ineligible.
                val resolvedContent =
                    when {
                        gate == PreparationGate.READY && ineligible == null && walletSyncing == null -> {
                            content
                        }

                        errorSheet != null -> {
                            content
                        }

                        else -> {
                            null
                        }
                    }
                LceState(
                    content = resolvedContent ?: initialLoadingState,
                    isLoading = resolvedContent == null,
                    error = errorSheet?.let(LceError::BottomSheet)
                )
            }
        }.stateIn(this)

    private fun prepareForVoting() {
        if (args.roundId.isEmpty() || args.mode != VoteProposalListMode.VOTING) {
            return
        }
        if (preparationJob?.isActive == true) {
            return
        }

        preparationErrorSheet.value = null
        // Reset the gate so a "Try again" from the error sheet re-suppresses the list
        // until the next prep attempt resolves; without this, the list would render
        // while the retry is in flight.
        preparationGate.value = PreparationGate.PREPARING
        preparationJob =
            viewModelScope.launch {
                runCatching {
                    prepareVotingRound(args.roundId)
                }.onSuccess { preparation ->
                    when (preparation) {
                        is VotingRoundPreparationResult.WalletSyncing -> {
                            walletSyncingSheet.value = buildWalletSyncingSheet()
                            preparationGate.value = PreparationGate.READY
                        }

                        is VotingRoundPreparationResult.Ineligible -> {
                            ineligibleSheet.value = buildIneligibleSheet(preparation, snapshotHeightFor(args.roundId))
                            preparationGate.value = PreparationGate.READY
                        }

                        is VotingRoundPreparationResult.Ready -> {
                            preparationGate.value = PreparationGate.READY
                        }
                    }
                }.onFailure { throwable ->
                    Log.e("VoteProposalList", "Failed to prepare voting round ${args.roundId}", throwable)
                    preparationErrorSheet.value = buildPreparationErrorSheet(throwable)
                    preparationGate.value = PreparationGate.READY
                }
            }
    }

    private fun buildPreparationErrorSheet(throwable: Throwable): ZashiConfirmationState {
        val rawMessage = throwable.message.orEmpty()
        return ZashiConfirmationState(
            icon = R.drawable.ic_reset_zashi_warning,
            title = stringRes(R.string.coinVote_error_configUnavailableTitle),
            message =
                when {
                    throwable is VotingSubmissionRecoverableException -> {
                        VotingErrorMapper.toUserFriendlyMessage(throwable)
                    }

                    rawMessage.isNotBlank() -> {
                        VotingErrorMapper.toUserFriendlyMessage(rawMessage)
                    }

                    else -> {
                        stringRes(R.string.vote_error_voting_unavailable_message)
                    }
                },
            primaryAction =
                ButtonState(
                    text = stringRes(R.string.coinVote_common_tryAgain),
                    style = ButtonStyle.PRIMARY,
                    onClick = {
                        preparationErrorSheet.value = null
                        prepareForVoting()
                    }
                ),
            secondaryAction =
                ButtonState(
                    text = stringRes(R.string.coinVote_common_goBack),
                    style = ButtonStyle.TERTIARY,
                    onClick = ::goBackFromPreparationErrorSheet
                ),
            back = dismissPreparationErrorSheetBack
        )
    }

    private fun dismissPreparationErrorSheet() {
        preparationErrorSheet.value = null
    }

    private fun goBackFromPreparationErrorSheet() {
        dismissPreparationErrorSheet()
        onBack()
    }

    private fun dismissIneligibleErrorSheet() {
        ineligibleSheet.value = null
        onBack()
    }

    private fun buildIneligibleSheet(
        preparation: VotingRoundPreparationResult.Ineligible,
        snapshotHeight: Long,
    ): ZashiConfirmationState =
        ZashiConfirmationState.error(
            title = stringRes(R.string.coinVote_ineligible_titleNoVote),
            message = buildIneligibleMessage(preparation, snapshotHeight),
            primaryText = stringRes(R.string.coinVote_common_gotIt),
            primaryStyle = ButtonStyle.PRIMARY,
            onPrimary = ::dismissIneligibleErrorSheet,
            back = dismissIneligibleErrorSheetBack,
        )

    private fun dismissWalletSyncingSheet() {
        walletSyncingSheet.value = null
        onBack()
    }

    private fun buildWalletSyncingSheet(): ZashiConfirmationState =
        ZashiConfirmationState.error(
            title = stringRes(R.string.coinVote_walletSyncing_title),
            message = stringRes(R.string.coinVote_walletSyncing_subtitle),
            primaryText = stringRes(R.string.coinVote_common_gotIt),
            primaryStyle = ButtonStyle.PRIMARY,
            onPrimary = ::dismissWalletSyncingSheet,
            back = dismissWalletSyncingSheetBack,
        )

    private fun buildIneligibleMessage(
        preparation: VotingRoundPreparationResult.Ineligible,
        snapshotHeight: Long,
    ): StringResource {
        val snapshotLabel =
            snapshotHeight
                .takeIf { it > 0L }
                ?.let { NumberFormat.getNumberInstance(Locale.US).format(it) }
        return when (preparation.reason) {
            ModelVoteIneligibilityReason.NO_NOTES -> {
                if (snapshotLabel == null) {
                    stringRes(R.string.coinVote_ineligible_noNotesMessage)
                } else {
                    stringRes(R.string.vote_ineligible_no_notes_at_snapshot, snapshotLabel)
                }
            }

            ModelVoteIneligibilityReason.BALANCE_TOO_LOW -> {
                val eligibleWeightZec = "%.4f".format(preparation.eligibleWeight / ZATOSHI_PER_ZEC)
                if (snapshotLabel == null) {
                    stringRes(R.string.vote_ineligible_balance_too_low, eligibleWeightZec)
                } else {
                    stringRes(R.string.vote_ineligible_balance_too_low_at_snapshot, snapshotLabel, eligibleWeightZec)
                }
            }
        }
    }

    private fun resolveRound(rounds: List<VotingRound>): VotingRound? {
        val targetRoundId = args.roundId
        return when {
            targetRoundId.isNotEmpty() -> rounds.firstOrNull { it.id == targetRoundId }
            else -> rounds.firstOrNull { it.status == SessionStatus.ACTIVE }
        }
    }

    private fun createState(
        round: VotingRound,
        drafts: Map<Int, Int>,
        recovery: VotingRecoverySnapshot?
    ): VoteProposalListState {
        val mode = args.mode
        val proposals = round.proposals
        val displayedChoices =
            when (mode) {
                VoteProposalListMode.VOTED -> recovery?.effectiveChoices(proposals, drafts) ?: drafts
                else -> drafts
            }
        val votedCount = proposals.count { displayedChoices.containsKey(it.id) }

        return VoteProposalListState(
            mode = mode,
            roundTitle = stringRes(round.title),
            snapshotHeight = round.snapshotHeight.takeIf { it > 0 },
            votedCount = votedCount,
            totalCount = proposals.size,
            metaLine =
                when (mode) {
                    VoteProposalListMode.VOTING -> buildMetaLine(round, recovery)
                    VoteProposalListMode.VOTED -> buildVotedMetaLine(round, recovery)
                    VoteProposalListMode.REVIEW -> null
                },
            description = round.description.takeIf { it.isNotEmpty() }?.let(::stringRes),
            discussionUrl = round.discussionUrl,
            onViewMore =
                round.description.takeIf { it.isNotEmpty() }?.let { description ->
                    {
                        navigationRouter.forward(
                            VotePollDescriptionArgs(
                                title = round.title,
                                description = description,
                                discussionUrl = round.discussionUrl,
                            )
                        )
                    }
                },
            proposals = proposals.map { buildProposalRow(it, displayedChoices, round.id) },
            ctaButton = buildCtaButton(mode, proposals, displayedChoices, round.id),
            back = predictiveBack,
            onRoundTitleLongClick =
                if (mode == VoteProposalListMode.VOTING && getVersionInfo().isDebuggable) {
                    { fillAllProposalsWithFirstOption(round.id, proposals) }
                } else {
                    null
                },
        )
    }

    /**
     * Debug-only testing shortcut (see [VoteProposalListState.onRoundTitleLongClick]): sets
     * every proposal in the round to its own first option, replacing whatever was drafted
     * before, then persists the result exactly like a real per-proposal answer would be --
     * mirrors [co.electriccoin.zcash.ui.screen.voting.proposaldetail.VoteProposalDetailVM]'s own
     * `persistDraftsForCurrentRound` so a fast-filled round survives navigation/process death the
     * same way a manually-answered one does.
     */
    private fun fillAllProposalsWithFirstOption(
        roundId: String,
        proposals: List<Proposal>
    ) {
        viewModelScope.launch {
            val accountUuid = selectedAccountUuid.first()
            val allFirstOption = proposals.associate { proposal -> proposal.id to proposal.options.first().id }
            votingSessionStore.restoreDraftVotes(accountUuid, roundId, allFirstOption)
            persistDraftsForCurrentRound(accountUuid, roundId)
        }
    }

    private fun persistDraftsForCurrentRound(
        accountUuid: String,
        roundId: String
    ) {
        if (roundId.isEmpty()) return
        val snapshot = votingSessionStore.state.value.draftVotesFor(accountUuid, roundId)
        viewModelScope.launch {
            try {
                votingRecoveryRepository.storeDraftChoices(
                    accountUuid = accountUuid,
                    roundId = roundId,
                    draftChoices = snapshot
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                Log.e("VoteProposalList", "Failed to persist fast-filled drafts for round $roundId", throwable)
            }
        }
    }

    private fun buildProposalRow(
        proposal: Proposal,
        drafts: Map<Int, Int>,
        roundId: String
    ): VoteProposalRowState {
        val draftOptionId = drafts[proposal.id]
        val badge = draftOptionId?.let { buildVoteBadge(proposal, it) }

        return VoteProposalRowState(
            id = proposal.id,
            zipNumber = proposal.zipNumber?.let(::stringRes),
            title = stringRes(proposal.title),
            description = stringRes(proposal.description),
            voteBadge = badge,
            onClick = { onProposalTapped(roundId, proposal.id) },
        )
    }

    private fun buildVoteBadge(
        proposal: Proposal,
        optionId: Int
    ): VoteVoteBadgeState {
        val badgeInfo = proposal.voteBadgeInfo(optionId)

        return VoteVoteBadgeState(
            label = stringRes(badgeInfo.label),
            color = badgeInfo.color
        )
    }

    private fun buildCtaButton(
        mode: VoteProposalListMode,
        proposals: List<Proposal>,
        drafts: Map<Int, Int>,
        roundId: String,
    ): ButtonState? {
        if (mode == VoteProposalListMode.VOTED) {
            return null
        }

        if (proposals.isEmpty()) {
            return null
        }

        if (mode == VoteProposalListMode.REVIEW) {
            if (drafts.isEmpty()) {
                return null
            }
            return ButtonState(
                text = stringRes(R.string.coinVote_proposalList_ctaConfirmSubmit),
                style = ButtonStyle.PRIMARY,
                onClick = {
                    navigationRouter.forward(
                        VoteConfirmSubmissionArgs(
                            roundIdHex = roundId,
                            choicesJson = drafts.toChoicesJson()
                        )
                    )
                }
            )
        }

        val draftCount = proposals.count { drafts.containsKey(it.id) }
        val firstUnanswered = proposals.firstOrNull { !drafts.containsKey(it.id) }

        return when {
            draftCount == 0 -> {
                ButtonState(
                    text = stringRes(R.string.coinVote_proposalList_ctaStartVoting),
                    style = ButtonStyle.PRIMARY,
                    onClick = { onProposalTapped(roundId, proposals.first().id) }
                )
            }

            draftCount < proposals.size -> {
                ButtonState(
                    text = stringRes(R.string.coinVote_proposalList_ctaContinueVoting),
                    style = ButtonStyle.PRIMARY,
                    onClick = { firstUnanswered?.let { onProposalTapped(roundId, it.id) } }
                )
            }

            else -> {
                ButtonState(
                    text = stringRes(R.string.coinVote_proposalList_reviewTitle),
                    style = ButtonStyle.PRIMARY,
                    onClick = {
                        navigationRouter.forward(
                            VoteProposalListArgs(
                                roundId = roundId,
                                mode = VoteProposalListMode.REVIEW
                            )
                        )
                    }
                )
            }
        }
    }

    private fun buildMetaLine(
        round: VotingRound,
        recovery: VotingRecoverySnapshot?
    ): VoteProposalMetaLineState {
        val formatter = DateTimeFormatter.ofPattern("MMM d, yyyy").withZone(ZoneId.systemDefault())
        val dateLabel = stringRes(R.string.coinVote_proposalList_headerEndsAt, formatter.format(round.votingEnd))
        val votingPowerLabel =
            recovery?.eligibleWeight?.let { weight ->
                stringRes(R.string.coinVote_proposalList_votingPower, weight.toVotingWeightLabel())
            }

        return VoteProposalMetaLineState(
            leading = combineMetaLine(dateLabel, votingPowerLabel),
            trailing = null
        )
    }

    private fun buildVotedMetaLine(
        round: VotingRound,
        recovery: VotingRecoverySnapshot?
    ): VoteProposalMetaLineState {
        val formatter = DateTimeFormatter.ofPattern("MMM d, yyyy").withZone(ZoneId.systemDefault())
        val votedAt = recovery?.submittedAtEpochSeconds?.let(Instant::ofEpochSecond)
        val votedLabel =
            votedAt?.let { instant ->
                stringRes(R.string.coinVote_common_votedDate, formatter.format(instant))
            }
        val votingPowerLabel =
            recovery?.eligibleWeight?.let { weight ->
                stringRes(R.string.coinVote_proposalList_votingPower, weight.toVotingWeightLabel())
            }
        val dateLabel =
            votedLabel ?: stringRes(R.string.coinVote_proposalList_headerEndsAt, formatter.format(round.votingEnd))

        return VoteProposalMetaLineState(
            leading = combineMetaLine(dateLabel, votingPowerLabel),
            trailing = null
        )
    }

    private fun combineMetaLine(
        dateLabel: StringResource,
        votingPowerLabel: StringResource?,
    ): StringResource =
        if (votingPowerLabel == null) {
            dateLabel
        } else {
            stringRes(R.string.vote_proposal_list_meta_line, dateLabel, votingPowerLabel)
        }

    private fun onProposalTapped(roundId: String, proposalId: Int) {
        if (roundId.isEmpty()) return

        navigationRouter.forward(
            VoteProposalDetailArgs(
                proposalId = proposalId,
                roundId = roundId,
                isEditingFromReview = args.mode == VoteProposalListMode.REVIEW,
                isReadOnly = args.mode == VoteProposalListMode.VOTED,
            )
        )
    }

    private fun onBack() = navigationRouter.back()

    private fun snapshotHeightFor(roundId: String): Long =
        votingApiRepository.snapshot.value.rounds
            .firstOrNull { it.id == roundId }
            ?.snapshotHeight
            ?: 0L
}

private fun Map<Int, Int>.toChoicesJson(): String =
    JSONObject(toSortedMap().mapKeys { (proposalId, _) -> proposalId.toString() }).toString()

private fun Long.toVotingWeightLabel() = "%.4f ZEC".format(this / ZATOSHI_PER_ZEC)

private const val ZATOSHI_PER_ZEC = 100_000_000.0

private enum class PreparationGate {
    /** `prepareVotingRound` is in flight; suppress proposal-list content. */
    PREPARING,

    /** Eligibility resolved to `Ready`, or prep is not applicable for this mode. */
    READY,
}
