package co.electriccoin.zcash.ui.screen.transactionprogress

import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.ExactOutputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.RegularTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TPQMigrationTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.repository.SubmitProposalState
import co.electriccoin.zcash.ui.common.usecase.GetProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveTransactionSubmitStateUseCase
import co.electriccoin.zcash.ui.common.usecase.ViewTransactionsAfterSuccessfulProposalUseCase
import co.electriccoin.zcash.ui.design.component.QuantumSafeMedallionStyle
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.asPrivacySensitive
import co.electriccoin.zcash.ui.design.util.loadingImageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.withStyle
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import co.electriccoin.zcash.ui.design.R as DesignR

/**
 * The receipt and the medallion are optional: only the Quantum Safe migration sets them, every other progress state
 * (Send, Swap, Pay) is unchanged.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TransactionProgressTPQMigrationTest {
    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun state(receipt: TransactionReceiptState? = null) =
        TransactionProgressState(
            background = null,
            image = loadingImageRes(),
            title = stringRes("title"),
            subtitle = stringRes("subtitle").withStyle(),
            middleButton = null,
            primaryButton = null,
            secondaryButton = null,
            back = BackNavigation.BackHandler {},
            receipt = receipt,
        )

    @Test
    fun aRegularProgressStateHasNoReceipt() {
        assertNull(state().receipt)
    }

    @Test
    fun theReceiptKeepsItsRowsInOrder() {
        val receipt =
            TransactionReceiptState(
                label = stringRes("Successfully moved"),
                amount = Zatoshi(452_280_000L),
                rows =
                    listOf(
                        stringRes("To") to stringRes("PQ Transparent Address"),
                        stringRes("Network fee") to stringRes("0.0002 ZEC")
                    )
            )

        assertEquals(2, state(receipt).receipt?.rows?.size)
    }

    @Test
    fun theTPQMigrationShowsTheMovingMedallionWhileItIsSent() =
        runTest(UnconfinedTestDispatcher()) {
            assertEquals(QuantumSafeMedallionStyle.MOVING, progressOf(tpqProposal(), submitState = null).medallion)
        }

    @Test
    fun theMovingSubtitleHidesItsAmountUnderHideBalances() =
        runTest(UnconfinedTestDispatcher()) {
            val subtitle = progressOf(tpqProposal(), submitState = null).subtitle

            assertEquals(
                stringRes(
                    DesignR.string.pqMigration_progress_subtitleWithAmount,
                    stringRes(Zatoshi(10_280_000L)).asPrivacySensitive()
                ).withStyle(),
                subtitle
            )
        }

    @Test
    fun theTPQMigrationShowsTheMovedMedallionOnSuccess() =
        runTest(UnconfinedTestDispatcher()) {
            assertEquals(QuantumSafeMedallionStyle.MOVED, progressOf(tpqProposal(), success()).medallion)
        }

    @Test
    fun theMovingScreenHasNoWayOutUntilTheMoveEnds() =
        runTest(UnconfinedTestDispatcher()) {
            val view = mockk<ViewTransactionsAfterSuccessfulProposalUseCase>(relaxed = true)
            val moving = progressOf(tpqProposal(), submitState = null, viewTransactions = view)

            assertFalse(moving.showAppBar)
            assertTrue(moving.isContentCentered)
            moving.back.onBack()

            verify { view wasNot Called }
        }

    @Test
    fun theMovedScreenKeepsItsClose() =
        runTest(UnconfinedTestDispatcher()) {
            val view = mockk<ViewTransactionsAfterSuccessfulProposalUseCase>(relaxed = true)
            val moved = progressOf(tpqProposal(), success(), viewTransactions = view)

            moved.back.onBack()

            verify(exactly = 1) { view() }
        }

    @Test
    fun theFailedMoveKeepsItsClose() =
        runTest(UnconfinedTestDispatcher()) {
            val view = mockk<ViewTransactionsAfterSuccessfulProposalUseCase>(relaxed = true)
            val failed = progressOf(tpqProposal(), failure(), viewTransactions = view)

            failed.back.onBack()

            verify(exactly = 1) { view() }
        }

    @Test
    fun otherProposalsShowNoMedallionWhileTheyAreSent() =
        runTest(UnconfinedTestDispatcher()) {
            otherProposals().forEach { proposal ->
                val view = mockk<ViewTransactionsAfterSuccessfulProposalUseCase>(relaxed = true)
                val sending = progressOf(proposal, submitState = null, viewTransactions = view)
                assertNull(sending.medallion, proposal.toString())
                assertFalse(sending.showAppBar, proposal.toString())
                sending.back.onBack()
                verify { view wasNot Called }
            }
        }

    @Test
    fun otherProposalsShowNoMedallionOnSuccess() =
        runTest(UnconfinedTestDispatcher()) {
            otherProposals().forEach { proposal ->
                assertNull(progressOf(proposal, success()).medallion, proposal.toString())
            }
        }

    private fun tpqProposal() =
        TPQMigrationTransactionProposal(
            mockk<Proposal> {
                every { totalPaymentAmount() } returns Zatoshi(10_280_000L)
                every { totalFeeRequired() } returns Zatoshi(20_000L)
            }
        )

    private fun otherProposals(): List<TransactionProposal> =
        listOf(
            mockk<RegularTransactionProposal>(relaxed = true),
            mockk<ExactInputSwapTransactionProposal>(relaxed = true),
            mockk<ExactOutputSwapTransactionProposal>(relaxed = true)
        )

    private fun success() = SubmitProposalState.Result(SubmitResult.Success(txIds = listOf("txid")))

    private fun failure() =
        SubmitProposalState.Result(SubmitResult.Failure(txIds = listOf("txid"), code = 1, description = null))

    private fun TestScope.progressOf(
        proposal: TransactionProposal,
        submitState: SubmitProposalState?,
        viewTransactions: ViewTransactionsAfterSuccessfulProposalUseCase = mockk(relaxed = true)
    ): TransactionProgressState {
        val observeProposal = mockk<ObserveProposalUseCase>()
        every { observeProposal() } returns MutableStateFlow(proposal)
        val observeSubmitState = mockk<ObserveTransactionSubmitStateUseCase>()
        every { observeSubmitState() } returns MutableStateFlow(submitState)
        val getProposal = mockk<GetProposalUseCase>()
        coEvery { getProposal() } returns proposal
        val vm =
            TransactionProgressVM(
                observeTransactionProposal = observeProposal,
                observeTransactionSubmitState = observeSubmitState,
                getTransactionProposal = getProposal,
                viewTransactionsAfterSuccessfulProposal = viewTransactions,
                viewTransactionDetailAfterSuccessfulProposal = mockk(relaxed = true),
                sendEmail = mockk(relaxed = true),
                copyToClipboard = mockk(relaxed = true)
            )
        backgroundScope.launch { vm.state.collect() }
        return assertNotNull(vm.state.value)
    }
}
