package co.electriccoin.zcash.ui.screen.request.view

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import cash.z.ecc.android.sdk.model.FiatCurrencyConversion
import cash.z.ecc.sdk.type.ZcashCurrency
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.screen.request.model.AmountState
import co.electriccoin.zcash.ui.screen.request.model.MemoState
import co.electriccoin.zcash.ui.screen.request.model.QrCodeState
import co.electriccoin.zcash.ui.screen.request.model.Request
import co.electriccoin.zcash.ui.screen.request.model.RequestCurrency
import co.electriccoin.zcash.ui.screen.request.model.RequestState
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.time.Clock

/** An amount typed in the currency can go on only while there is a rate to turn it into ZEC. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RequestViewNextTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val withoutRate = ExchangeRateState.Data(currencyConversion = null, onRefresh = {})
    private val withRate =
        withoutRate.copy(currencyConversion = FiatCurrencyConversion(Clock.System.now(), priceOfZec = 50.0))

    @Test
    fun nextNeedsARateOnlyForAnAmountInTheCurrency() {
        var state by mutableStateOf(state(RequestCurrency.FIAT, withRate))
        composeTestRule.setContent {
            ZcashTheme { RequestView(state = state, snackbarHostState = SnackbarHostState()) }
        }
        next().assertIsEnabled()

        state = state(RequestCurrency.FIAT, withoutRate)
        next().assertIsNotEnabled()

        for (exchangeRate in listOf(withoutRate, ExchangeRateState.OptedOut, ExchangeRateState.Paused)) {
            state = state(RequestCurrency.ZEC, exchangeRate)
            next().assertIsEnabled()
        }
    }

    private fun next() =
        composeTestRule.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.general_next))

    private fun state(
        currency: RequestCurrency,
        exchangeRate: ExchangeRateState
    ) = RequestState.Amount(
        request =
            Request(
                amountState = AmountState("125", currency, isValid = true),
                memoState = MemoState.Valid("", 0, "0"),
                qrCodeState = QrCodeState("", "0", ""),
            ),
        exchangeRateState = exchangeRate,
        zcashCurrency = ZcashCurrency.ZEC,
        onAmount = {},
        onSwitch = {},
        back = BackNavigation.BackHandler {},
        onDone = {},
    )
}
