package co.electriccoin.zcash.ui.screen.transactiondetail

import cash.z.ecc.android.sdk.model.TransactionId
import cash.z.ecc.android.sdk.model.TransactionOverview
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.Zip318Kind
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.mapper.SwapSupportMapper
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.repository.TransactionMetadata
import co.electriccoin.zcash.ui.common.usecase.DetailedTransactionData
import co.electriccoin.zcash.ui.common.usecase.GetTransactionDetailByIdUseCase
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByAddress
import co.electriccoin.zcash.ui.screen.transactiondetail.info.SendShieldedState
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
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The detail of a payment offers its recipient's address to copy and to save only once it is known. */
@OptIn(ExperimentalCoroutinesApi::class)
class TransactionDetailVMRecipientTest {
    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun aPaymentWithoutAKnownRecipientHasNoAddressAndNoSaveButton() =
        runTest {
            val state = stateFor(recipient = null)

            val info = assertIs<SendShieldedState>(state.info)
            assertNull(info.address)
            assertNull(info.onTransactionAddressClick)
            assertNull(state.primaryButton)
        }

    @Test
    fun aPaymentWithAKnownRecipientShowsItAndOffersToSaveIt() =
        runTest {
            val state = stateFor(recipient = WalletAddress.Unified.new(ADDRESS))

            val info = assertIs<SendShieldedState>(state.info)
            assertEquals(stringResByAddress(ADDRESS), info.address)
            assertNotNull(info.onTransactionAddressClick)
            assertEquals(stringRes(R.string.transactionHistory_saveAddress), state.primaryButton?.text)
        }

    private fun TestScope.stateFor(recipient: WalletAddress?): TransactionDetailState {
        val transaction =
            mockk<SendTransaction.Success>(relaxed = true) {
                every { id } returns mockk<TransactionId> { every { txIdString() } returns TX_ID }
                every { amount } returns Zatoshi(110_000L)
                every { memoCount } returns 0
                every { overview } returns
                    mockk<TransactionOverview>(relaxed = true) {
                        every { tpqReceived } returns null
                        every { zip318Kind } returns Zip318Kind.NOT_CLASSIFIED
                    }
            }
        val data =
            DetailedTransactionData(
                transaction = transaction,
                memos = null,
                contact = null,
                metadata = TransactionMetadata(isBookmarked = false, isRead = true, note = null, swapMetadata = null),
                swap = null,
                reloadHandle = mockk(relaxed = true),
                recipient = recipient,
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
        return vm.state.value
    }
}

private const val TX_ID = "recipienttxid"
private const val ADDRESS = "u1recipient"
