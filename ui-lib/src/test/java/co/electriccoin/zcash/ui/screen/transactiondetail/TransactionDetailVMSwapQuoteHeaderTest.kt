package co.electriccoin.zcash.ui.screen.transactiondetail

import cash.z.ecc.android.sdk.model.FiatCurrency
import cash.z.ecc.android.sdk.model.TransactionId
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.mapper.SwapSupportMapper
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.repository.TransactionMetadata
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import co.electriccoin.zcash.ui.common.usecase.DetailedTransactionData
import co.electriccoin.zcash.ui.common.usecase.GetTransactionDetailByIdUseCase
import co.electriccoin.zcash.ui.common.usecase.SwapQuoteStatusData
import co.electriccoin.zcash.ui.design.component.SwapQuoteHeaderState
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByAddress
import co.electriccoin.zcash.ui.design.util.stringResByDynamicCurrencyNumber
import co.electriccoin.zcash.ui.design.util.stringResByNumber
import co.electriccoin.zcash.ui.screen.transactiondetail.info.SendSwapState
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The quote header of a swap detail. A swap that is never looked up, such as a Maya swap while SwapKit is switched
 * off, shows both sides from its saved record, with the saved recipient and price tolerance, instead of loading
 * forever; a looked-up swap whose status is still loading keeps both sides loading.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TransactionDetailVMSwapQuoteHeaderTest {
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
    fun anUntrackedSwapShowsItsSavedAmountsAssetsAndRecipient() =
        runTest {
            val swapMetadata = savedSwap(provider = "maya")
            val info =
                swapInfo(
                    swapMetadata = swapMetadata,
                    swap =
                        SwapQuoteStatusData(
                            isLoading = false,
                            metadata = swapMetadata,
                            savedStatus = SwapStatus.PENDING
                        ),
                )

            val from = assertNotNull(info.quoteHeader.from)
            assertEquals(stringResByNumber(AMOUNT_IN), from.amount)
            assertEquals(stringResByDynamicCurrencyNumber(AMOUNT_IN_USD, "$"), from.fiatAmount)
            assertEquals(stringRes("zec"), from.token)
            assertEquals(imageRes(R.drawable.ic_zec_round_full), from.bigIcon)
            val to = assertNotNull(info.quoteHeader.to)
            assertEquals(stringResByNumber(AMOUNT_OUT), to.amount)
            assertEquals(stringResByDynamicCurrencyNumber(AMOUNT_OUT_USD, "$"), to.fiatAmount)
            assertEquals(stringRes("btc"), to.token)
            assertEquals(stringRes("BTC"), to.chain)
            assertEquals(stringResByAddress(RECIPIENT), info.recipientAddress)
            assertEquals(stringResByNumber(SLIPPAGE, 0) + stringRes("%"), info.maxSlippage)
        }

    @Test
    fun aTrackedSwapWhoseStatusIsLoadingKeepsItsHeaderLoading() =
        runTest {
            val swapMetadata = savedSwap(provider = "near")
            val info = swapInfo(swapMetadata = swapMetadata, swap = SwapQuoteStatusData(metadata = swapMetadata))

            assertEquals(SwapQuoteHeaderState(null, null), info.quoteHeader)
            assertNull(info.recipientAddress)
            assertNull(info.maxSlippage)
        }

    private fun savedSwap(provider: String) =
        TransactionSwapMetadata(
            depositAddress = "t1mayavault",
            provider = provider,
            totalFees = Zatoshi(0),
            totalFeesUsd = BigDecimal.ZERO,
            lastUpdated = Instant.ofEpochSecond(1_700_000_000),
            origin = SwapAssetTestFixture.zecSimpleAsset(),
            destination = SwapAssetTestFixture.simpleAsset(),
            mode = SwapMode.EXACT_INPUT,
            status = SwapStatus.PENDING,
            amountOutFormatted = AMOUNT_OUT,
            depositTxId = TX_ID,
            slippage = SLIPPAGE,
            amountInFormatted = AMOUNT_IN,
            destinationAddress = RECIPIENT,
            amountInUsd = AMOUNT_IN_USD,
            amountOutUsd = AMOUNT_OUT_USD,
            originAssetId = "ZEC.ZEC",
            destinationAssetId = "BTC.BTC",
            quotedAmountOutFormatted = AMOUNT_OUT,
        )

    private fun TestScope.swapInfo(
        swapMetadata: TransactionSwapMetadata,
        swap: SwapQuoteStatusData,
    ): SendSwapState {
        val transaction =
            mockk<SendTransaction.Success>(relaxed = true) {
                every { id } returns mockk<TransactionId> { every { txIdString() } returns TX_ID }
                every { amount } returns Zatoshi(10_000_000)
                every { memoCount } returns 0
                every { timestamp } returns Instant.ofEpochSecond(1_700_000_100)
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
                swap = swap,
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
        return assertIs<SendSwapState>(vm.state.value.info)
    }
}

private const val TX_ID = "deposittxid"
private const val RECIPIENT = "bc1qrecipient"
private val AMOUNT_IN = BigDecimal("0.5")
private val AMOUNT_IN_USD = BigDecimal("15.25")
private val AMOUNT_OUT = BigDecimal("0.00012")
private val AMOUNT_OUT_USD = BigDecimal("14.80")
private val SLIPPAGE = BigDecimal.ONE
