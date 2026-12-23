package co.electriccoin.zcash.ui.screen.swap

import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.zodlAccount
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coVerify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The PQ spending warning (MOB-2986) of a swap from ZEC shows over the Swap form when the user taps Get a Quote:
 * Cancel keeps the form as it is and requests nothing, Continue Anyway requests the quote. A swap into ZEC never asks.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapVMTPQSpendWarningTest {
    private val mainDispatcher = UnconfinedTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun getAQuoteShowsTheWarningBeforeAnyQuoteIsRequested() =
        runTest {
            val harness = fromZecHarness(tpqSpendingAccount(shielded = 0L))
            val sheet = harness.vm.tpqSpendingWarning

            harness.onRequestSwapQuoteClick(AMOUNT, null, ADDRESS)

            val warning = assertNotNull(sheet.value)
            assertEquals(stringRes(R.string.pqSpend_warning_title_swap), warning.title)
            assertEquals(stringRes(R.string.pqSpend_warning_message_swap), warning.message)
            coVerify(exactly = 0) { harness.requestSwapQuote.requestExactInput(any(), any(), any(), any(), any()) }
        }

    @Test
    fun cancelKeepsTheFormAndRequestsNothing() =
        runTest {
            val harness = fromZecHarness(tpqSpendingAccount())
            val sheet = harness.vm.tpqSpendingWarning
            val before = harness.capturedState

            harness.onRequestSwapQuoteClick(AMOUNT, null, ADDRESS)
            assertEquals(stringRes(R.string.pqSpend_warning_message_swap_part), assertNotNull(sheet.value).message)
            assertNotNull(assertNotNull(sheet.value).secondaryAction).onClick()
            advanceUntilIdle()

            assertNull(sheet.value)
            assertEquals(before.amountTextState, harness.capturedState.amountTextState)
            assertEquals(before.swapAsset, harness.capturedState.swapAsset)
            assertEquals(false, harness.capturedState.isRequestingQuote)
            coVerify(exactly = 0) { harness.requestSwapQuote.requestExactInput(any(), any(), any(), any(), any()) }
        }

    @Test
    fun continueAnywayRequestsTheQuoteOnce() =
        runTest {
            val harness = fromZecHarness(tpqSpendingAccount())
            val sheet = harness.vm.tpqSpendingWarning

            harness.onRequestSwapQuoteClick(AMOUNT, null, ADDRESS)
            assertNotNull(sheet.value).primaryAction.onClick()
            advanceUntilIdle()

            assertNull(sheet.value)
            coVerify(exactly = 1) {
                harness.requestSwapQuote.requestExactInput(AMOUNT, ADDRESS, any(), any(), any())
            }
        }

    @Test
    fun aSwapIntoZecNeverAsks() =
        runTest {
            val harness = swapVmHarness(account = tpqSpendingAccount())
            harness.collectState(this)
            val sheet = harness.vm.tpqSpendingWarning

            harness.onRequestSwapQuoteClick(AMOUNT, null, ADDRESS)

            assertNull(sheet.value)
            coVerify(exactly = 1) {
                harness.requestSwapQuote.requestFlexInputIntoZec(any(), any(), any(), any(), any())
            }
        }

    @Test
    fun withoutTPQFundsTheQuoteIsRequestedRightAway() =
        runTest {
            val harness = fromZecHarness(spendableAccount(spendable = Zatoshi(500_000_000)))
            val sheet = harness.vm.tpqSpendingWarning

            harness.onRequestSwapQuoteClick(AMOUNT, null, ADDRESS)

            assertNull(sheet.value)
            coVerify(exactly = 1) { harness.requestSwapQuote.requestExactInput(any(), any(), any(), any(), any()) }
        }

    @Test
    fun aCancelledRefundWarningNeverShowsTheTPQWarning() =
        runTest {
            val harness =
                swapVmHarness(refundWarningResult = false, account = tpqSpendingAccount())
            harness.collectState(this)
            harness.onChangeButtonClick()
            val sheet = harness.vm.tpqSpendingWarning

            harness.onRequestSwapQuoteClick(AMOUNT, BigDecimal("100"), ADDRESS)

            assertNull(sheet.value)
        }

    /**
     * A Zodl account that can spend PQ funds: [shielded] in Orchard and [TPQ_ZATOSHI] at its PQ address. [AMOUNT] is 1
     * ZEC, so it is above the default shielded funds of half a ZEC.
     */
    private fun tpqSpendingAccount(shielded: Long = SHIELDED_ZATOSHI) =
        zodlAccount(
            shielded = shielded,
            tpq = TPQBalance(spendable = Zatoshi(TPQ_ZATOSHI), pending = Zatoshi(0L)),
            isTPQSpendingEnabled = true,
        )

    private fun TestScope.fromZecHarness(account: WalletAccount): SwapVmHarness {
        val harness = swapVmHarness(account = account)
        harness.collectState(this)
        harness.onChangeButtonClick()
        return harness
    }
}

private val AMOUNT = BigDecimal("1")

private const val ADDRESS = "destination-address"

private const val SHIELDED_ZATOSHI = 50_000_000L

private const val TPQ_ZATOSHI = 500_000_000L
