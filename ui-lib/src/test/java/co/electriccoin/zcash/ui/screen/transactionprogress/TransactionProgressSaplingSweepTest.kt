package co.electriccoin.zcash.ui.screen.transactionprogress

import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.MigrationSweepTransactionProposal
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.repository.SubmitProposalState
import co.electriccoin.zcash.ui.common.usecase.GetProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveTransactionSubmitStateUseCase
import co.electriccoin.zcash.ui.design.util.asPrivacySensitive
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.withStyle
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import co.electriccoin.zcash.ui.design.R as DesignR

/**
 * A Sapling-sourced migration sweep names Sapling → Ironwood and only the amount this transaction moves (after the
 * fee), hidden under Hide Balances. An Orchard sweep keeps the generic copy.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TransactionProgressSaplingSweepTest {
    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun aSaplingSweepNamesTheMovedAmountWhileItIsSent() =
        runTest(UnconfinedTestDispatcher()) {
            assertEquals(
                stringRes(
                    DesignR.string.saplingMigration_progress_sendingWithAmount,
                    stringRes(MOVED).asPrivacySensitive()
                ).withStyle(),
                progressOf(saplingSweep(), submitState = null).subtitle
            )
        }

    @Test
    fun aSaplingSweepNamesTheMovedAmountOnSuccess() =
        runTest(UnconfinedTestDispatcher()) {
            assertEquals(
                stringRes(
                    DesignR.string.saplingMigration_progress_successWithAmount,
                    stringRes(MOVED).asPrivacySensitive()
                ).withStyle(),
                progressOf(saplingSweep(), success()).subtitle
            )
        }

    @Test
    fun aSaplingSweepClaimsThePaymentAfterTheFeeNotTheBalanceOrTheDraw() {
        val subtitle = assertNotNull(saplingSweep().saplingSweepSubtitle(SENDING))

        assertEquals(stringRes(SENDING, stringRes(MOVED).asPrivacySensitive()).withStyle(), subtitle)
        listOf(BALANCE, DRAWN).forEach { notClaimed ->
            assertNotEquals(stringRes(SENDING, stringRes(notClaimed).asPrivacySensitive()).withStyle(), subtitle)
        }
    }

    @Test
    fun anOrchardSweepKeepsTheGenericCopy() =
        runTest(UnconfinedTestDispatcher()) {
            val orchard = sweep(sapling = 0L, orchard = DRAWN.value)

            assertNull(orchard.saplingSweepSubtitle(SENDING))
            assertEquals(
                stringRes(DesignR.string.migrationSending_subtitle).withStyle(),
                progressOf(orchard, submitState = null).subtitle
            )
            assertEquals(
                stringRes(DesignR.string.migrationSuccess_subtitle).withStyle(),
                progressOf(orchard, success()).subtitle
            )
        }

    private fun saplingSweep() = sweep(sapling = DRAWN.value, orchard = 0L)

    private fun sweep(
        sapling: Long,
        orchard: Long
    ) = MigrationSweepTransactionProposal(
        amount = BALANCE,
        proposal =
            mockk<Proposal> {
                every { amountDrawnFrom(any()) } returns Zatoshi(0L)
                every { amountDrawnFrom(TransactionPool.SAPLING) } returns Zatoshi(sapling)
                every { amountDrawnFrom(TransactionPool.ORCHARD) } returns Zatoshi(orchard)
                every { totalPaymentAmount() } returns MOVED
                every { totalFeeRequired() } returns Zatoshi(DRAWN.value - MOVED.value)
            }
    )

    private fun success() = SubmitProposalState.Result(SubmitResult.Success(txIds = listOf("txid")))

    private fun TestScope.progressOf(
        proposal: MigrationSweepTransactionProposal,
        submitState: SubmitProposalState?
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
                viewTransactionsAfterSuccessfulProposal = mockk(relaxed = true),
                viewTransactionDetailAfterSuccessfulProposal = mockk(relaxed = true),
                sendEmail = mockk(relaxed = true),
                copyToClipboard = mockk(relaxed = true)
            )
        backgroundScope.launch { vm.state.collect() }
        return assertNotNull(vm.state.value)
    }

    private companion object {
        val SENDING = DesignR.string.saplingMigration_progress_sendingWithAmount
        val BALANCE = Zatoshi(900_000_000L)
        val DRAWN = Zatoshi(300_000_000L)
        val MOVED = Zatoshi(299_980_000L)
    }
}
