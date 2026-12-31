package co.electriccoin.zcash.ui.screen.exchangerate.settings

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.model.FiatCurrency
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.VersionInfo
import co.electriccoin.zcash.ui.common.provider.IsCurrencyConversionAllowedProvider
import co.electriccoin.zcash.ui.common.provider.IsExchangeRateEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.PreferredFiatProvider
import co.electriccoin.zcash.ui.common.usecase.NavigateToSelectFiatCurrencyUseCase
import co.electriccoin.zcash.ui.common.usecase.OptInExchangeRateUseCase
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByFiatDisplayName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class ExchangeRateSettingsVM(
    isCurrencyConversionAllowedProvider: IsCurrencyConversionAllowedProvider,
    private val navigationRouter: NavigationRouter,
    private val optInExchangeRate: OptInExchangeRateUseCase,
    private val isExchangeRateEnabledStorageProvider: IsExchangeRateEnabledStorageProvider,
    private val preferredFiatProvider: PreferredFiatProvider,
    private val navigateToSelectFiatCurrency: NavigateToSelectFiatCurrencyUseCase,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private var isOptedInOriginal = false

    private var selectedCurrencyOriginal: FiatCurrency? = null

    private val isOptedIn = MutableStateFlow(false)

    private val selectedCurrency = MutableStateFlow<FiatCurrency?>(null)

    /** Follows the saved choice, not the one that is only selected on the screen. */
    private val isPaused =
        combine(
            isExchangeRateEnabledStorageProvider.observe(),
            isCurrencyConversionAllowedProvider.observe()
        ) { isEnabled, isAllowed -> isEnabled == true && !isAllowed }

    val state =
        combine(
            isOptedIn,
            selectedCurrency.filterNotNull(),
            isPaused
        ) { isOptedIn, selectedCurrency, isPaused ->
            createState(isOptedIn, selectedCurrency, isPaused)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
            initialValue = null
        )

    init {
        viewModelScope.launch {
            isOptedInOriginal = isExchangeRateEnabledStorageProvider.get() == true
            selectedCurrencyOriginal = preferredFiatProvider.get() ?: FiatCurrency.USD
            isOptedIn.update { isOptedInOriginal }
            selectedCurrency.update { selectedCurrencyOriginal }
        }
    }

    private fun createState(
        isOptedIn: Boolean,
        selectedCurrency: FiatCurrency,
        isPaused: Boolean
    ) = ExchangeRateSettingsState(
        isOptedIn = SimpleCheckboxState(isOptedIn, ::onOptInClick),
        isOptedOut = SimpleCheckboxState(!isOptedIn, ::onOptOutClick),
        currencyField =
            if (isOptedIn && VersionInfo.IS_CMC_AVAILABLE) {
                CurrencyFieldState(
                    code = stringRes(selectedCurrency.code),
                    name = stringResByFiatDisplayName(selectedCurrency),
                    onClick = ::onSelectCurrencyClick
                )
            } else {
                null
            },
        saveButton =
            ButtonState(
                stringRes(R.string.currencyConversion_saveBtn),
                onClick = ::onOptInExchangeRateUsdClick,
                isEnabled = isOptedIn != isOptedInOriginal || selectedCurrency != selectedCurrencyOriginal,
                hapticFeedbackType = HapticFeedbackType.Confirm
            ),
        back = predictiveBack,
        info =
            when {
                isPaused -> stringRes(R.string.currencyConversion_infoPaused)
                VersionInfo.IS_CMC_AVAILABLE -> stringRes(R.string.currencyConversion_infoWorks)
                else -> null
            }
    )

    private fun onBack() = navigationRouter.back()

    private fun onOptInClick() = isOptedIn.update { true }

    private fun onOptInExchangeRateUsdClick() =
        viewModelScope.launch { optInExchangeRate(isOptedIn.value, selectedCurrency.value) }

    private fun onOptOutClick() = isOptedIn.update { false }

    private fun onSelectCurrencyClick() =
        viewModelScope.launch {
            navigateToSelectFiatCurrency(selectedCurrency.value)?.let { picked ->
                selectedCurrency.update { picked }
            }
        }
}
