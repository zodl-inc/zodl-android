package co.electriccoin.zcash.ui.screen.transactiondetail

import cash.z.ecc.android.sdk.model.TransactionId
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.mapper.SwapSupportMapper
import co.electriccoin.zcash.ui.common.model.FakeSwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.repository.TransactionMetadata
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import co.electriccoin.zcash.ui.common.usecase.CopyToClipboardUseCase
import co.electriccoin.zcash.ui.common.usecase.DetailedTransactionData
import co.electriccoin.zcash.ui.common.usecase.GetTransactionDetailByIdUseCase
import co.electriccoin.zcash.ui.common.usecase.MarkTxMemoAsReadUseCase
import co.electriccoin.zcash.ui.common.usecase.SwapQuoteStatusData
import co.electriccoin.zcash.ui.screen.transactiondetail.info.SendSwapState
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The swap detail shows the memo of the deposit transaction, the swap instruction of a memo deposit such as
 * Maya's, and a tap copies it; a swap whose deposit carries no memo, such as a NEAR swap, shows none. A Maya swap's
 * deposit address is the vault saved with it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TransactionDetailVMSwapMemoTest {
    private val copyToClipboard = mockk<CopyToClipboardUseCase>(relaxed = true)
    private val markTxMemoAsRead = mockk<MarkTxMemoAsReadUseCase>(relaxed = true)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun aSwapDepositWithAMemoShowsItAndATapCopiesIt() =
        runTest {
            val info = swapInfo(memos = listOf(MEMO))

            val memo =
                info.memo.memos
                    .orEmpty()
                    .single()
            memo.onClick()

            verify(exactly = 1) { copyToClipboard(value = MEMO) }
        }

    @Test
    fun aSwapDepositWithoutAMemoShowsNone() =
        runTest {
            assertTrue(
                swapInfo(memos = null)
                    .memo.memos
                    .orEmpty()
                    .isEmpty()
            )
            assertEquals(emptyList(), swapInfo(memos = emptyList()).memo.memos)
        }

    @Test
    fun openingATransactionWithAMemoMarksItsMemoAsRead() =
        runTest {
            swapInfo(memos = listOf(MEMO))

            verify(exactly = 1) { markTxMemoAsRead(TX_ID) }
        }

    @Test
    fun openingATransactionWithoutAMemoMarksNothingAsRead() =
        runTest {
            swapInfo(memos = null)

            verify(exactly = 0) { markTxMemoAsRead(any()) }
        }

    /**
     * A two-output Maya deposit shows the vault its value went to, saved with the swap, as its deposit address,
     * never the transaction's displayed recipient, which may be the memo note's unified address.
     */
    @Test
    fun aSharedDepositSwapShowsTheSavedVaultAsItsDepositAddress() =
        runTest {
            val info =
                swapInfo(
                    memos = listOf(MEMO),
                    recipient = WalletAddress.Unified.new("u1mayamemo"),
                    depositAddress = "t1mayavault"
                )

            info.onDepositAddressClick()

            verify(exactly = 1) { copyToClipboard(value = "t1mayavault") }
        }

    /** A NEAR swap's deposit address stays the transaction's recipient, as before. */
    @Test
    fun aNearSwapShowsTheTransactionRecipientAsItsDepositAddress() =
        runTest {
            val info =
                swapInfo(
                    memos = null,
                    recipient = WalletAddress.Transparent.new("t1neardeposit"),
                    provider = "near",
                    depositAddress = "t1saved"
                )

            info.onDepositAddressClick()

            verify(exactly = 1) { copyToClipboard(value = "t1neardeposit") }
        }

    private fun TestScope.swapInfo(
        memos: List<String>?,
        recipient: WalletAddress? = null,
        provider: String = "maya",
        depositAddress: String = "t1mayavault",
    ): SendSwapState {
        val swapMetadata =
            TransactionSwapMetadata(
                depositAddress = depositAddress,
                provider = provider,
                totalFees = Zatoshi(0),
                totalFeesUsd = BigDecimal.ZERO,
                lastUpdated = Instant.ofEpochSecond(1_700_000_000),
                origin = SwapAssetTestFixture.zecSimpleAsset(),
                destination = SwapAssetTestFixture.simpleAsset(),
                mode = SwapMode.EXACT_INPUT,
                status = SwapStatus.PENDING,
                amountOutFormatted = BigDecimal("0.007"),
                depositTxId = TX_ID,
            )
        val transaction =
            mockk<SendTransaction.Success>(relaxed = true) {
                every { id } returns mockk<TransactionId> { every { txIdString() } returns TX_ID }
                every { amount } returns Zatoshi(10_000_000)
                every { memoCount } returns memos.orEmpty().size
            }
        val data =
            DetailedTransactionData(
                transaction = transaction,
                memos = memos,
                contact = null,
                metadata =
                    TransactionMetadata(
                        isBookmarked = false,
                        isRead = true,
                        note = null,
                        swapMetadata = swapMetadata
                    ),
                swap =
                    SwapQuoteStatusData(
                        status = FakeSwapQuoteStatus(status = SwapStatus.PENDING),
                        isLoading = false,
                        metadata = swapMetadata
                    ),
                reloadHandle = mockk(relaxed = true),
                recipient = recipient,
            )
        val vm =
            TransactionDetailVM(
                getTransactionDetailById =
                    mockk<GetTransactionDetailByIdUseCase> { every { observe(TX_ID) } returns flowOf(data) },
                markTxMemoAsRead = markTxMemoAsRead,
                transactionDetailArgs = TransactionDetailArgs(TX_ID),
                copyToClipboard = copyToClipboard,
                navigationRouter = mockk(relaxed = true),
                sendTransactionAgain = mockk(relaxed = true),
                flipTransactionBookmark = mockk(relaxed = true),
                mapper = mockk<CommonTransactionDetailMapper>(relaxed = true),
                getSwapMessage = SwapSupportMapper(),
            )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }
        return assertIs<SendSwapState>(vm.state.value.info)
    }
}

private const val TX_ID = "deposittxid"

private const val MEMO = "=:b:bc1qrecipient/u1refund:714956/3/0"
