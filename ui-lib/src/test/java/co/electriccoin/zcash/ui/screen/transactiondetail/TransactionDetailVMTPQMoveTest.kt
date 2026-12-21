package co.electriccoin.zcash.ui.screen.transactiondetail

import cash.z.ecc.android.sdk.model.TransactionId
import cash.z.ecc.android.sdk.model.TransactionOverview
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.Zip318Kind
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.mapper.SwapSupportMapper
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.repository.TransactionMetadata
import co.electriccoin.zcash.ui.common.usecase.DetailedTransactionData
import co.electriccoin.zcash.ui.common.usecase.GetTransactionDetailByIdUseCase
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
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

/** A move to our PQ transparent address carries the same title and icon in its detail as in its Activity row. */
@OptIn(ExperimentalCoroutinesApi::class)
class TransactionDetailVMTPQMoveTest {
    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun aMoveShowsItsTPQTitleAndIconInEveryPhase() =
        runTest {
            assertHeader(
                mockk<SendTransaction.Success>(relaxed = true),
                R.string.transaction_movedToPq,
                R.drawable.ic_transaction_pq_move
            )
            assertHeader(
                mockk<SendTransaction.Pending>(relaxed = true),
                R.string.transaction_history_movingToPq,
                R.drawable.ic_transaction_pq_move_pending
            )
            assertHeader(
                mockk<SendTransaction.Failed>(relaxed = true),
                R.string.transaction_movingToPqFailed,
                R.drawable.ic_transaction_pq_move_failed
            )
        }

    @Test
    fun anOrdinarySendKeepsTheSentTitleAndIcon() =
        runTest {
            assertHeader(
                mockk<SendTransaction.Success>(relaxed = true),
                R.string.transaction_sent,
                R.drawable.ic_transaction_sent,
                received = null
            )
        }

    private fun TestScope.assertHeader(
        transaction: SendTransaction,
        title: Int,
        icon: Int,
        received: Zatoshi? = Zatoshi(5_000L),
    ) {
        every { transaction.id } returns mockk<TransactionId> { every { txIdString() } returns TX_ID }
        every { transaction.amount } returns Zatoshi(10_000L)
        every { transaction.memoCount } returns 0
        every { transaction.overview } returns
            mockk<TransactionOverview>(relaxed = true) {
                every { tpqReceived } returns received
                every { zip318Kind } returns Zip318Kind.NOT_CLASSIFIED
            }
        val data =
            DetailedTransactionData(
                transaction = transaction,
                memos = null,
                contact = null,
                metadata = TransactionMetadata(isBookmarked = false, isRead = true, note = null, swapMetadata = null),
                swap = null,
                reloadHandle = mockk(relaxed = true),
                recipient = null,
            )
        val vm =
            TransactionDetailVM(
                getTransactionDetailById =
                    mockk<GetTransactionDetailByIdUseCase> { every { observe(TX_ID) } returns flowOf(data) },
                markTxMemoAsRead = mockk(relaxed = true),
                transactionDetailArgs = TransactionDetailArgs(TX_ID),
                copyToClipboard = mockk(relaxed = true),
                navigationRouter = mockk(relaxed = true),
                sendTransactionAgain = mockk(relaxed = true),
                flipTransactionBookmark = mockk(relaxed = true),
                mapper = CommonTransactionDetailMapper(),
                getSwapMessage = SwapSupportMapper(),
            )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }

        val header = vm.state.value.header
        assertEquals(stringRes(title), header.title)
        assertEquals(imageRes(icon), header.icons.last())
    }
}

private const val TX_ID = "pqmovetxid"
