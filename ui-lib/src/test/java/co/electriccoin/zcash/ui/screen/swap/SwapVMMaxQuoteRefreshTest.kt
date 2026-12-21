package co.electriccoin.zcash.ui.screen.swap

import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.zodlAccount
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.design.component.MaxFeedback
import co.electriccoin.zcash.ui.design.component.MaxVariant
import co.electriccoin.zcash.ui.design.component.NumberTextFieldInnerState
import co.electriccoin.zcash.ui.screen.swap.quote.FakeSwapQuote
import io.mockk.coVerify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * [SwapVM] quote-linked Max (decision D1): while the Max intent is active every quote refresh re-fills the From
 * amount with `MaxFillPolicy.refresh(baseline, spendable, adjust)`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapVMMaxQuoteRefreshTest {
    private var quoteCounter = 0

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /**
     * Quotes differ by amount, so the repository's state flow emits each one. [provider] is the provider of the
     * selected quote the aggregated repository emits.
     */
    private fun SwapVmHarness.refreshQuote(provider: SwapProvider = SwapProvider.NEAR) {
        quoteCounter++
        quoteFlow.value =
            SwapQuoteData.Success(
                FakeSwapQuote(
                    destinationAsset = SwapAssetTestFixture.asset(),
                    mode = SwapMode.EXACT_INPUT,
                    amountInFormatted = BigDecimal(quoteCounter),
                    provider = provider
                )
            )
    }

    private fun SwapVmHarness.setSpendable(spendable: Long) {
        accountFlow.value = spendableAccount(Zatoshi(spendable))
    }

    private fun SwapVmHarness.fill(): BigDecimal? = capturedState.amountTextState.amount

    /** The proposal reserves [reserve] (its fee plus the buffer); the account holds `baseline + reserve` at the tap. */
    private fun TestScope.tappedMax(
        baseline: Long = 100_000_000,
        reserve: Long = 20_000,
        spendableAtTap: Long = baseline + reserve
    ): SwapVmHarness =
        maxHarness(
            max = Zatoshi(baseline),
            account = spendableAccount(Zatoshi(spendableAtTap)),
            reserve = Zatoshi(reserve)
        ).also { it.onMaxClick() }

    /** A software account that can spend [pq] of PQ transparent funds on top of its [shielded] ones. */
    private fun pqAccount(shielded: Long, pq: Long) =
        zodlAccount(
            shielded = shielded,
            tpq = TPQBalance(spendable = Zatoshi(pq), pending = Zatoshi(0L)),
            isTPQSpendingEnabled = true
        )

    /**
     * Max never spends PQ transparent funds, so they must not offset a shielded drop: the fill falls by the whole drop,
     * also when it is smaller than the PQ funds (X <= P) and when it is larger (X > P).
     */
    @Test
    fun spendablePqFundsDoNotOffsetAShieldedDrop() =
        runTest {
            val pq = 30_000_000L
            val harness =
                maxHarness(
                    max = Zatoshi(100_000_000),
                    account = pqAccount(shielded = 100_020_000, pq = pq),
                    reserve = Zatoshi(20_000)
                ).also { it.onMaxClick() }
            harness.refreshQuote()
            assertEquals(0, BigDecimal("1").compareTo(harness.fill()))

            // X = 0.1 ZEC < P: the fill drops by all of X, not by X - P (nothing)
            harness.accountFlow.value = pqAccount(shielded = 90_020_000, pq = pq)
            harness.refreshQuote()
            assertEquals(0, BigDecimal("0.9").compareTo(harness.fill()))

            // X = 0.4 ZEC > P: the fill drops by all of X, not by X - P
            harness.accountFlow.value = pqAccount(shielded = 60_020_000, pq = pq)
            harness.refreshQuote()
            assertEquals(0, BigDecimal("0.6").compareTo(harness.fill()))
        }

    @Test
    fun aBalanceTheScreenReadAtTheTapDoesNotChangeTheReserve() =
        runTest {
            // A sync landed between the proposal and the tap's balance read: the screen saw 0.05 ZEC more than the
            // proposal spent. The reserve still is the proposal's 20_000, not 0.05 ZEC + 20_000.
            val harness = tappedMax(spendableAtTap = 105_020_000)
            harness.setSpendable(60_000_000)
            harness.refreshQuote()

            assertEquals(0, BigDecimal("0.5998").compareTo(harness.fill()))
        }

    @Test
    fun aRefreshWithEnoughFundsKeepsTheBaseline() =
        runTest {
            val harness = tappedMax()
            harness.refreshQuote()

            assertEquals(0, BigDecimal("1").compareTo(harness.fill()))
        }

    @Test
    fun aRefreshLowersTheFillWhenSpendableFellBelowTheBaselineAndRestoresIt() =
        runTest {
            val harness = tappedMax()
            harness.setSpendable(60_000_000)
            harness.refreshQuote()
            // net of the 20_000 reserve captured at the tap: 0.6 - 0.0002
            assertEquals(0, BigDecimal("0.5998").compareTo(harness.fill()))

            harness.setSpendable(500_000_000)
            harness.refreshQuote()
            assertEquals(0, BigDecimal("1").compareTo(harness.fill()))
        }

    @Test
    fun aGrossSpendableJustAboveTheBaselineStillLowersTheFillByTheFeeAndBuffer() =
        runTest {
            // gross 1.0001 is above the 1.0 baseline, but net of fee and buffer it is 0.9999
            val harness = tappedMax()
            harness.setSpendable(100_010_000)
            harness.refreshQuote()

            assertEquals(0, BigDecimal("0.9999").compareTo(harness.fill()))
        }

    @Test
    fun aMultiNoteReserveLowersTheFillByExactlyTheSpendableDrop() =
        runTest {
            // 3 notes: real fee 15_000 plus a 10_000 buffer, a 25_000 reserve (not one marginal fee)
            val harness = tappedMax(reserve = 25_000)
            harness.setSpendable(100_025_000 - 5_000)
            harness.refreshQuote()

            assertEquals(0, BigDecimal("0.99995").compareTo(harness.fill()))
        }

    @Test
    fun aRefreshWithNothingLeftToFillClearsTheAmountEndsTheIntentAndShowsTheMaxError() =
        runTest {
            val harness = tappedMax()
            harness.setSpendable(15_000) // net of fee and buffer: nothing
            harness.refreshQuote()

            assertNull(harness.fill())
            assertNull(harness.capturedState.maxHint)
            assertEquals(MaxFeedback.Error(MaxVariant.SWAP), harness.capturedState.maxError)

            // The intent ended: funds that arrive later are not picked up
            harness.setSpendable(500_000_000)
            harness.refreshQuote()
            assertNull(harness.fill())
        }

    @Test
    fun aRefreshDoesNotAlterTheQuoteTheQuoteScreenShows() =
        runTest {
            val harness = tappedMax()
            harness.refreshQuote()
            val shownQuote = harness.quoteFlow.value

            harness.setSpendable(60_000_000)
            harness.refreshQuote()
            val refilledQuote = harness.quoteFlow.value

            // Only the form underneath follows spendable funds; no quote is requested or replaced by the refill
            assertEquals(0, BigDecimal("0.5998").compareTo(harness.fill()))
            assertEquals(2, quoteCounter)
            assertEquals(BigDecimal(1), ((shownQuote as SwapQuoteData.Success).quote.amountInFormatted))
            assertEquals(BigDecimal(2), ((refilledQuote as SwapQuoteData.Success).quote.amountInFormatted))
            coVerify(exactly = 0) { harness.requestSwapQuote.requestExactInput(any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) {
                harness.requestSwapQuote.requestFlexInputIntoZec(any(), any(), any(), any(), any())
            }
        }

    /**
     * The repository emits the selected quote of the round, NEAR's or Maya's, and a provider switch emits the newly
     * selected one: Max refills from each, whichever provider quoted it.
     */
    @Test
    fun maxFollowsTheSelectedQuoteOfEitherProvider() =
        runTest {
            val harness = tappedMax()
            harness.setSpendable(60_000_000)
            harness.refreshQuote(provider = SwapProvider.MAYA)
            assertEquals(0, BigDecimal("0.5998").compareTo(harness.fill()))

            harness.setSpendable(80_000_000)
            harness.refreshQuote(provider = SwapProvider.NEAR)
            assertEquals(0, BigDecimal("0.7998").compareTo(harness.fill()))

            harness.setSpendable(500_000_000)
            harness.refreshQuote(provider = SwapProvider.MAYA)
            assertEquals(0, BigDecimal("1").compareTo(harness.fill()))
        }

    @Test
    fun newSpendableFundsNeverRaiseTheFillAboveTheBaseline() =
        runTest {
            val harness = tappedMax()
            harness.setSpendable(900_000_000)
            harness.refreshQuote()

            assertEquals(0, BigDecimal("1").compareTo(harness.fill()))
        }

    @Test
    fun theRefreshKeepsTheHint() =
        runTest {
            val harness = tappedMax()
            harness.refreshQuote()

            assertEquals(MaxFeedback.Hint, harness.capturedState.maxHint)
        }

    @Test
    fun fiatModeFollowsTheSameZecFill() =
        runTest {
            // (0.6 - 2 * 0.0001) ZEC * $30 = 17.994, floored to cents
            val harness = tappedMax()
            harness.onSwapCurrencyTypeClick(null)
            harness.setSpendable(60_000_000)
            harness.refreshQuote()

            assertEquals(0, BigDecimal("17.99").compareTo(harness.fill()))
        }

    @Test
    fun aManualEditStopsTheRefreshes() =
        runTest {
            val harness = tappedMax()
            harness.onTextFieldChange(NumberTextFieldInnerState.fromAmount(BigDecimal("0.25")))
            harness.refreshQuote()

            assertEquals(0, BigDecimal("0.25").compareTo(harness.fill()))
        }

    @Test
    fun flippingTheDirectionStopsTheRefreshes() =
        runTest {
            val harness = tappedMax()
            harness.onChangeButtonClick() // INTO_ZEC
            harness.onChangeButtonClick() // FROM_ZEC again, the amount field was kept
            harness.onTextFieldChange(NumberTextFieldInnerState.fromAmount(BigDecimal("0.5")))
            harness.setSpendable(60_000_000)
            harness.refreshQuote()

            assertEquals(0, BigDecimal("0.5").compareTo(harness.fill()))
        }

    @Test
    fun changingTheAssetStopsTheRefreshes() =
        runTest {
            val harness =
                maxHarness(max = Zatoshi(100_000_000), assetResult = SwapAssetTestFixture.asset(tokenTicker = "btc"))
            harness.onMaxClick()
            harness.onSwapAssetPickerClick()
            harness.onTextFieldChange(NumberTextFieldInnerState.fromAmount(BigDecimal("0.5")))
            harness.setSpendable(60_000_000)
            harness.refreshQuote()

            assertEquals(0, BigDecimal("0.5").compareTo(harness.fill()))
        }

    @Test
    fun withoutAMaxIntentARefreshLeavesTheAmountAlone() =
        runTest {
            val harness = maxHarness(max = Zatoshi(100_000_000))
            harness.onTextFieldChange(NumberTextFieldInnerState.fromAmount(BigDecimal("0.4")))
            harness.refreshQuote()

            assertEquals(0, BigDecimal("0.4").compareTo(harness.fill()))
        }

    @Test
    fun aFailedMaxStartsNoRefreshes() =
        runTest {
            val harness = maxHarness(max = Zatoshi(1))
            harness.failMax(co.electriccoin.zcash.ui.common.datasource.MaxSendAmountFailure.OTHER)
            harness.onMaxClick()
            harness.refreshQuote()

            assertNull(harness.fill())
        }

    @Test
    fun theQuoteAdjustIsTheIdentity() {
        val quote = FakeSwapQuote(destinationAsset = SwapAssetTestFixture.asset(), mode = SwapMode.EXACT_INPUT)

        assertEquals(Zatoshi(123), SwapMaxAmountFormatter.quoteAdjust(quote)(Zatoshi(123)))
        assertEquals(Zatoshi(123), SwapMaxAmountFormatter.quoteAdjust(null)(Zatoshi(123)))
    }
}
