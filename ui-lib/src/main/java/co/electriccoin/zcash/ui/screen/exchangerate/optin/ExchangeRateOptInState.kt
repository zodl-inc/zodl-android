package co.electriccoin.zcash.ui.screen.exchangerate.optin

import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.screen.exchangerate.settings.CurrencyFieldState

data class ExchangeRateOptInState(
    val currencyField: CurrencyFieldState?,
    val info: StringResource?,
    val onEnableClick: () -> Unit,
    val back: BackNavigation,
    val onSkipClick: () -> Unit,
)
