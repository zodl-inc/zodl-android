package co.electriccoin.zcash.ui.screen.transactionprogress

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.ExactOutputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.repository.SubmitProposalState
import co.electriccoin.zcash.ui.common.usecase.GetProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveTransactionSubmitStateUseCase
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
import kotlin.test.assertNotNull

/** A pending deposit is described as what the title calls it: a swap, or a payment for CrossPay. */
@OptIn(ExperimentalCoroutinesApi::class)
class TransactionProgressSwapPendingTest {
    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun aPendingSwapIsDescribedAsASwap() =
        runTest(UnconfinedTestDispatcher()) {
            val state = pendingStateOf(mockk<ExactInputSwapTransactionProposal>(relaxed = true))

            assertEquals(stringRes(R.string.swapAndPay_pendingSwapTitle), state.title)
            assertEquals(stringRes(R.string.swapAndPay_pendingSwapInfo).withStyle(), state.subtitle)
        }

    @Test
    fun aPendingPaymentIsDescribedAsAPayment() =
        runTest(UnconfinedTestDispatcher()) {
            val state = pendingStateOf(mockk<ExactOutputSwapTransactionProposal>(relaxed = true))

            assertEquals(stringRes(R.string.swapAndPay_pendingPayTitle), state.title)
            assertEquals(stringRes(R.string.swapAndPay_pendingPayInfo).withStyle(), state.subtitle)
        }

    private fun TestScope.pendingStateOf(proposal: SwapTransactionProposal): TransactionProgressState {
        val submitState = SubmitProposalState.Result(SubmitResult.GrpcFailure(txIds = listOf("txid")))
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
}
