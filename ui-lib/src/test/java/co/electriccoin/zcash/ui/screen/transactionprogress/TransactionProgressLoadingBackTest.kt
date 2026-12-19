package co.electriccoin.zcash.ui.screen.transactionprogress

import co.electriccoin.zcash.ui.common.datasource.RegularTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.usecase.ObserveProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveTransactionSubmitStateUseCase
import co.electriccoin.zcash.ui.common.usecase.ViewTransactionsAfterSuccessfulProposalUseCase
import co.electriccoin.zcash.ui.design.util.BackNavigation
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Back before the progress screen has a state: blocked while a proposal can be on its way out, and a way out when there
 * is none, because the state then never comes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TransactionProgressLoadingBackTest {
    private val viewTransactions = mockk<ViewTransactionsAfterSuccessfulProposalUseCase>(relaxed = true)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun backIsBlockedWhileThereIsAProposalToSubmit() {
        backBeforeTheFirstState(mockk<RegularTransactionProposal>(relaxed = true))

        verify(exactly = 0) { viewTransactions() }
    }

    @Test
    fun backClosesTheScreenWithoutAProposal() {
        backBeforeTheFirstState(proposal = null)

        verify(exactly = 1) { viewTransactions() }
    }

    private fun backBeforeTheFirstState(proposal: TransactionProposal?) {
        val proposals = MutableStateFlow(proposal)
        val vm =
            TransactionProgressVM(
                observeTransactionProposal =
                    mockk<ObserveProposalUseCase> {
                        every { this@mockk.invoke() } returns proposals.filterNotNull()
                        every { observeNullable() } returns proposals
                    },
                observeTransactionSubmitState =
                    mockk<ObserveTransactionSubmitStateUseCase> {
                        every { this@mockk.invoke() } returns MutableStateFlow(null)
                    },
                getTransactionProposal = mockk(relaxed = true),
                viewTransactionsAfterSuccessfulProposal = viewTransactions,
                viewTransactionDetailAfterSuccessfulProposal = mockk(relaxed = true),
                sendEmail = mockk(relaxed = true),
                copyToClipboard = mockk(relaxed = true)
            )

        assertNull(vm.state.value)
        assertIs<BackNavigation.BackHandler>(vm.loadingBack).onBack()
    }
}
