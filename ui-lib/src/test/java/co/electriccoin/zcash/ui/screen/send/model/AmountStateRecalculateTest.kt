package co.electriccoin.zcash.ui.screen.send.model

import cash.z.ecc.android.sdk.model.FiatCurrencyConversion
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.util.getString
import co.electriccoin.zcash.ui.design.util.stringRes
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Clock

/** The currency field is hidden while currency conversion is paused, so its text goes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AmountStateRecalculateTest {
    private val context = RuntimeEnvironment.getApplication()
    private val rate =
        ExchangeRateState.Data(
            isLoading = false,
            currencyConversion = FiatCurrencyConversion(Clock.System.now(), priceOfZec = 50.0),
            onRefresh = {}
        )

    @Test
    fun anAmountTypedInTheCurrencyStaysAsItsZecWorth() {
        val paused = assertIs<AmountState.Valid>(typedInCurrency("125").recalculate(ExchangeRateState.Paused))

        assertEquals(Zatoshi(250_000_000), paused.zatoshi)
        assertEquals("", paused.fiatValue.getString(context))
        assertEquals(AmountField.FIAT, paused.lastFieldChangedByUser)
    }

    @Test
    fun aTextThatIsNoAmountBecomesAnEmptyZecAmount() {
        val typed = assertIs<AmountState.Invalid>(typedInCurrency("."))
        val paused = typed.recalculate(ExchangeRateState.Paused)

        assertEquals("", paused.value.getString(context))
        assertEquals("", paused.fiatValue.getString(context))
    }

    @Test
    fun anAmountTypedInZecOnlyLosesItsFiatText() {
        val typed = AmountState.newFromZec("2", "", false, rate)
        val paused = assertIs<AmountState.Valid>(typed.recalculate(ExchangeRateState.Paused))

        assertEquals(Zatoshi(200_000_000), paused.zatoshi)
        assertEquals("", paused.fiatValue.getString(context))
    }

    @Test
    fun theOtherStatesKeepTheTextOfTheCurrencyField() {
        val typed =
            AmountState.Invalid(
                value = stringRes(""),
                fiatValue = stringRes("125"),
                lastFieldChangedByUser = AmountField.FIAT
            )

        val withoutRate = rate.copy(currencyConversion = null)
        for (state in listOf(ExchangeRateState.OptedOut, ExchangeRateState.OptIn, withoutRate)) {
            assertEquals("125", typed.recalculate(state).fiatValue.getString(context))
        }
        assertEquals(Zatoshi(250_000_000), assertIs<AmountState.Valid>(typed.recalculate(rate)).zatoshi)
    }

    private fun typedInCurrency(text: String) = AmountState.newFromFiat("", text, false, rate)

    private fun AmountState.recalculate(exchangeRateState: ExchangeRateState) =
        recalculate(context, isTransparentOrTextRecipient = false, exchangeRateState = exchangeRateState)
}
