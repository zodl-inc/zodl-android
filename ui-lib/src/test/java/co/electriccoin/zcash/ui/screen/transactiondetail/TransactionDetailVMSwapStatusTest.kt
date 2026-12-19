package co.electriccoin.zcash.ui.screen.transactiondetail

import cash.z.ecc.android.sdk.model.FiatCurrency
import cash.z.ecc.android.sdk.model.TransactionId
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.mapper.SwapSupportMapper
import co.electriccoin.zcash.ui.common.model.FakeSwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.repository.TransactionMetadata
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import co.electriccoin.zcash.ui.common.usecase.DetailedTransactionData
import co.electriccoin.zcash.ui.common.usecase.GetTransactionDetailByIdUseCase
import co.electriccoin.zcash.ui.common.usecase.SwapQuoteStatusData
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.transactiondetail.info.SendSwapState
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The swap detail shows the saved status of a swap that is never looked up, with the actions that status allows,
 * and the refunded amount of a refunded swap from the looked-up status, else from the amount saved with the record;
 * a refunded swap whose amount is not known shows none rather than one that keeps loading.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TransactionDetailVMSwapStatusTest {
    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkObject(FiatCurrency.USD)
        every { FiatCurrency.USD.symbol } returns "$"
    }

    @AfterTest
    fun tearDown() {
        unmockkObject(FiatCurrency.USD)
        Dispatchers.resetMain()
    }

    @Test
    fun anUntrackedSwapShowsItsSavedStatus() =
        runTest {
            val state = detailState(swap = untracked(SwapStatus.SUCCESS))

            assertEquals(SwapStatus.SUCCESS, assertIs<SendSwapState>(state.info).status)
        }

    @Test
    fun anUntrackedCompletedSwapOffersToAddANote() =
        runTest {
            val state = detailState(swap = untracked(SwapStatus.SUCCESS))

            assertEquals(stringRes(R.string.annotation_addArticle), assertNotNull(state.secondaryButton).text)
        }

    @Test
    fun anUntrackedPendingSwapOffersNoNote() =
        runTest {
            assertNull(detailState(swap = untracked(SwapStatus.PENDING)).secondaryButton)
        }

    @Test
    fun aRefundedSwapShowsTheLookedUpRefundedAmount() =
        runTest {
            val info =
                swapInfo(
                    swap = tracked(FakeSwapQuoteStatus(SwapStatus.REFUNDED, refundedFormatted = BigDecimal("0.09"))),
                )

            assertNotNull(info.refundedAmount)
        }

    @Test
    fun aRefundedSwapFallsBackToTheSavedRefundedAmount() =
        runTest {
            val info =
                swapInfo(
                    swap = tracked(FakeSwapQuoteStatus(SwapStatus.REFUNDED)),
                    savedRefundedAmount = BigDecimal("0.09"),
                )

            assertNotNull(info.refundedAmount)
        }

    @Test
    fun anUntrackedRefundedSwapShowsTheSavedRefundedAmount() =
        runTest {
            val info = swapInfo(swap = untracked(SwapStatus.REFUNDED), savedRefundedAmount = BigDecimal("0.09"))

            assertEquals(SwapStatus.REFUNDED, info.status)
            assertNotNull(info.refundedAmount)
        }

    @Test
    fun aRefundedSwapWithoutAKnownAmountShowsNone() =
        runTest {
            assertNull(swapInfo(swap = tracked(FakeSwapQuoteStatus(SwapStatus.REFUNDED))).refundedAmount)
        }

    @Test
    fun aSavedRefundedAmountIsNotShownForAnotherStatus() =
        runTest {
            val info =
                swapInfo(
                    swap = tracked(FakeSwapQuoteStatus(SwapStatus.SUCCESS)),
                    savedRefundedAmount = BigDecimal("0.09"),
                )

            assertNull(info.refundedAmount)
        }

    private fun untracked(status: SwapStatus) = { metadata: TransactionSwapMetadata ->
        SwapQuoteStatusData(isLoading = false, metadata = metadata, savedStatus = status)
    }

    private fun tracked(status: SwapQuoteStatus) = { metadata: TransactionSwapMetadata ->
        SwapQuoteStatusData(status = status, isLoading = false, metadata = metadata)
    }

    private suspend fun swapInfo(
        swap: (TransactionSwapMetadata) -> SwapQuoteStatusData,
        savedRefundedAmount: BigDecimal? = null,
    ): SendSwapState = assertIs<SendSwapState>(detailState(swap, savedRefundedAmount).info)

    /**
     * Awaits the first state built from the transaction rather than reading `state.value` once, so the result does
     * not depend on whether the state was built before the read.
     */
    private suspend fun detailState(
        swap: (TransactionSwapMetadata) -> SwapQuoteStatusData,
        savedRefundedAmount: BigDecimal? = null,
    ): TransactionDetailState {
        val swapMetadata =
            TransactionSwapMetadata(
                depositAddress = "u1flashnetdeposit",
                provider = "flashnet",
                totalFees = Zatoshi(0),
                totalFeesUsd = BigDecimal.ZERO,
                lastUpdated = Instant.ofEpochSecond(1_700_000_000),
                origin = SwapAssetTestFixture.zecSimpleAsset(),
                destination = SwapAssetTestFixture.simpleAsset(),
                mode = SwapMode.EXACT_INPUT,
                status = SwapStatus.PENDING,
                amountOutFormatted = BigDecimal("0.007"),
                depositTxId = TX_ID,
                refundedAmountFormatted = savedRefundedAmount,
            )
        val transaction =
            mockk<SendTransaction.Success>(relaxed = true) {
                every { id } returns mockk<TransactionId> { every { txIdString() } returns TX_ID }
                every { amount } returns Zatoshi(10_000_000)
                every { memoCount } returns 0
            }
        val data =
            DetailedTransactionData(
                transaction = transaction,
                memos = null,
                contact = null,
                metadata =
                    TransactionMetadata(
                        isBookmarked = false,
                        isRead = true,
                        note = null,
                        swapMetadata = swapMetadata
                    ),
                swap = swap(swapMetadata),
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
                mapper = mockk<CommonTransactionDetailMapper>(relaxed = true),
                getSwapMessage = SwapSupportMapper(),
            )
        return vm.state.first { it.info != null }
    }
}

private const val TX_ID = "deposittxid"
