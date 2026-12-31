package co.electriccoin.zcash.ui.screen.voting.proposaldetail

import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.voting.Proposal
import co.electriccoin.zcash.ui.common.model.voting.SessionStatus
import co.electriccoin.zcash.ui.common.model.voting.VotingRound
import co.electriccoin.zcash.ui.common.repository.ConfigurationRepository
import co.electriccoin.zcash.ui.common.repository.VotingApiRepository
import co.electriccoin.zcash.ui.common.repository.VotingApiSnapshot
import co.electriccoin.zcash.ui.common.repository.VotingChainConfigRepository
import co.electriccoin.zcash.ui.common.repository.VotingRecoveryRepository
import co.electriccoin.zcash.ui.common.repository.VotingSessionStore
import co.electriccoin.zcash.ui.common.repository.VotingSessionStoreImpl
import co.electriccoin.zcash.ui.common.usecase.ObserveSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.PrecomputeVotingSnapshotBundlesUseCase
import co.electriccoin.zcash.ui.common.usecase.WarmVotingPirProofsUseCase
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.screen.voting.proposaldetail.bottomsheet.PollEndedSheetState
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * voting-5.0.0 background-precompute port: covers the screen-entry trigger
 * wiring added to [VoteProposalDetailVM]'s `init` block, which was previously untested. Most
 * importantly, asserts the `!args.isReadOnly` eligibility-confirmed proxy actually gates
 * [PrecomputeVotingSnapshotBundlesUseCase] -- a read-only (already-voted) visit must not trigger
 * it, while an active voting/review visit must.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VoteProposalDetailVMTest {
    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `read-only proposal detail warms PIR proofs but does not precompute snapshot bundles`() =
        runTest {
            val warmVotingPirProofs = mockk<WarmVotingPirProofsUseCase>(relaxed = true)
            val precomputeVotingSnapshotBundles = mockk<PrecomputeVotingSnapshotBundlesUseCase>(relaxed = true)

            vm(
                args = args(isReadOnly = true),
                warmVotingPirProofs = warmVotingPirProofs,
                precomputeVotingSnapshotBundles = precomputeVotingSnapshotBundles
            )
            advanceUntilIdle()

            coVerify(exactly = 1) { warmVotingPirProofs() }
            coVerify(exactly = 0) { precomputeVotingSnapshotBundles(any()) }
        }

    @Test
    fun `active voting proposal detail warms PIR proofs and precomputes snapshot bundles`() =
        runTest {
            val warmVotingPirProofs = mockk<WarmVotingPirProofsUseCase>(relaxed = true)
            val precomputeVotingSnapshotBundles = mockk<PrecomputeVotingSnapshotBundlesUseCase>(relaxed = true)

            vm(
                args = args(isReadOnly = false),
                warmVotingPirProofs = warmVotingPirProofs,
                precomputeVotingSnapshotBundles = precomputeVotingSnapshotBundles
            )
            advanceUntilIdle()

            coVerify(exactly = 1) { warmVotingPirProofs() }
            coVerify(exactly = 1) { precomputeVotingSnapshotBundles(ROUND_ID) }
        }

    @Test
    fun `review-edit proposal detail is not read-only and precomputes snapshot bundles`() =
        runTest {
            val warmVotingPirProofs = mockk<WarmVotingPirProofsUseCase>(relaxed = true)
            val precomputeVotingSnapshotBundles = mockk<PrecomputeVotingSnapshotBundlesUseCase>(relaxed = true)

            vm(
                args = args(isReadOnly = false, isEditingFromReview = true),
                warmVotingPirProofs = warmVotingPirProofs,
                precomputeVotingSnapshotBundles = precomputeVotingSnapshotBundles
            )
            advanceUntilIdle()

            coVerify(exactly = 1) { precomputeVotingSnapshotBundles(ROUND_ID) }
        }

    @Test
    fun `back of the poll ended sheet and its Close hide the sheet and leave the screen`() =
        runTest {
            val leaves =
                listOf<(PollEndedSheetState) -> Unit>(
                    { assertIs<BackNavigation.PredictiveBack>(it.back).onBack() },
                    { it.closeButton.onClick() }
                )
            leaves.forEach { leave ->
                val navigationRouter = mockk<NavigationRouter>(relaxed = true)
                val vm = endedPollVm(navigationRouter = navigationRouter)

                leave(assertNotNull(sheetOf(vm)))
                runCurrent()

                assertNull(sheetOf(vm))
                assertNotNull(vm.state.value.content)
                verify(exactly = 1) { navigationRouter.back() }
            }
        }

    @Test
    fun `a read-only visit of an ended poll shows no poll ended sheet`() =
        runTest {
            val vm = endedPollVm(isReadOnly = true)

            assertNotNull(vm.state.value.content)
            assertNull(sheetOf(vm))
        }

    private fun sheetOf(vm: VoteProposalDetailVM) =
        vm.state.value.content
            ?.pollEndedSheet

    private fun TestScope.endedPollVm(
        isReadOnly: Boolean = false,
        navigationRouter: NavigationRouter = mockk(relaxed = true),
    ): VoteProposalDetailVM {
        val account =
            mockk<WalletAccount> {
                every { sdkAccount } returns Account.new(AccountUuid.new(ByteArray(16) { it.toByte() }))
            }
        val vm =
            vm(
                args = args(isReadOnly = isReadOnly),
                warmVotingPirProofs = mockk(relaxed = true),
                precomputeVotingSnapshotBundles = mockk(relaxed = true),
                votingApiRepository =
                    mockk(relaxed = true) {
                        every { snapshot } returns MutableStateFlow(VotingApiSnapshot(rounds = listOf(endedRound())))
                    },
                votingSessionStore = VotingSessionStoreImpl(),
                navigationRouter = navigationRouter,
                observeSelectedWalletAccount = mockk { every { require() } returns flowOf(account) },
            )
        backgroundScope.launch { vm.state.collect { } }
        runCurrent()
        return vm
    }

    private fun endedRound() =
        VotingRound(
            id = ROUND_ID,
            title = "Round",
            description = "",
            discussionUrl = null,
            snapshotHeight = 1,
            snapshotDate = Instant.EPOCH,
            votingStart = Instant.EPOCH,
            votingEnd = Instant.EPOCH,
            proposals = listOf(Proposal(id = 1, title = "Proposal", description = "", options = emptyList())),
            status = SessionStatus.COMPLETED,
        )

    private fun args(
        isReadOnly: Boolean,
        isEditingFromReview: Boolean = false
    ) = VoteProposalDetailArgs(
        proposalId = 1,
        roundId = ROUND_ID,
        isEditingFromReview = isEditingFromReview,
        isReadOnly = isReadOnly
    )

    private fun vm(
        args: VoteProposalDetailArgs,
        warmVotingPirProofs: WarmVotingPirProofsUseCase,
        precomputeVotingSnapshotBundles: PrecomputeVotingSnapshotBundlesUseCase,
        votingApiRepository: VotingApiRepository = mockk(relaxed = true),
        configurationRepository: ConfigurationRepository = mockk(relaxed = true),
        votingChainConfigRepository: VotingChainConfigRepository = mockk(relaxed = true),
        votingRecoveryRepository: VotingRecoveryRepository = mockk(relaxed = true),
        votingSessionStore: VotingSessionStore = mockk(relaxed = true),
        navigationRouter: NavigationRouter = mockk(relaxed = true),
        observeSelectedWalletAccount: ObserveSelectedWalletAccountUseCase = mockk(relaxed = true),
    ) = VoteProposalDetailVM(
        args = args,
        votingApiRepository = votingApiRepository,
        configurationRepository = configurationRepository,
        votingChainConfigRepository = votingChainConfigRepository,
        votingRecoveryRepository = votingRecoveryRepository,
        votingSessionStore = votingSessionStore,
        navigationRouter = navigationRouter,
        warmVotingPirProofs = warmVotingPirProofs,
        precomputeVotingSnapshotBundles = precomputeVotingSnapshotBundles,
        observeSelectedWalletAccount = observeSelectedWalletAccount,
    )

    private companion object {
        const val ROUND_ID = "round-id"
    }
}
