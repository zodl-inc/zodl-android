package co.electriccoin.zcash.ui.screen.swap.info

import androidx.lifecycle.ViewModel
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.ExternalUrl
import co.electriccoin.zcash.ui.screen.swap.icon
import co.electriccoin.zcash.ui.util.CURRENCY_TICKER
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The swap info sheet, showing the logo of every provider the app quotes; a provider switched off is left out. */
class SwapInfoVM(
    private val navigationRouter: NavigationRouter,
    private val swapRepository: SwapRepository,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    val state: StateFlow<SwapInfoState> = MutableStateFlow(createState()).asStateFlow()

    private fun createState() =
        SwapInfoState.create(
            providerIcons =
                SwapProvider.entries
                    .reversed()
                    .filter { it in swapRepository.providers }
                    .map { it.icon() },
            message = message(),
            onLearnMoreClick = ::onLearnMoreClick,
            back = predictiveBack,
        )

    private fun message(): StringResource =
        if (SwapProvider.MAYA in swapRepository.providers) {
            stringRes(R.string.swap_info_message)
        } else {
            stringRes(R.string.swap_info_message_near, CURRENCY_TICKER, CURRENCY_TICKER, CURRENCY_TICKER)
        }

    private fun onBack() = navigationRouter.back()

    private fun onLearnMoreClick() = navigationRouter.replace(ExternalUrl(LEARN_MORE_URL))
}

private const val LEARN_MORE_URL = "https://support.zodl.com/article/26-swapping-into-zec"
