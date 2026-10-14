package co.electriccoin.zcash.ui.screen.swap.info

import androidx.lifecycle.ViewModel
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.screen.ExternalUrl
import co.electriccoin.zcash.ui.screen.swap.icon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SwapInfoVM(
    private val navigationRouter: NavigationRouter
) : ViewModel() {
    val state: StateFlow<SwapInfoState> = MutableStateFlow(createState()).asStateFlow()

    private fun createState() =
        SwapInfoState(
            onBack = ::onBack,
            onLearnMoreClick = ::onLearnMoreClick,
            providerIcons = SwapProvider.entries.reversed().map { it.icon() },
        )

    private fun onBack() = navigationRouter.back()

    private fun onLearnMoreClick() = navigationRouter.replace(ExternalUrl(LEARN_MORE_URL))
}

private const val LEARN_MORE_URL = "https://support.zodl.com/article/26-swapping-into-zec"
