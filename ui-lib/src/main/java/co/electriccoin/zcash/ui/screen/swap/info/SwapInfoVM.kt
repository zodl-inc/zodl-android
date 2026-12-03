package co.electriccoin.zcash.ui.screen.swap.info

import androidx.lifecycle.ViewModel
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.ExternalUrl
import co.electriccoin.zcash.ui.screen.swap.icon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The swap info sheet, showing the logo of every provider the app quotes; a provider switched off is left out. */
class SwapInfoVM(
    private val navigationRouter: NavigationRouter,
    private val swapRepository: SwapRepository,
) : ViewModel() {
    val state: StateFlow<SwapInfoState> = MutableStateFlow(createState()).asStateFlow()

    private fun createState() =
        SwapInfoState.create(
            providerIcons =
                SwapProvider.entries
                    .reversed()
                    .filter { it in swapRepository.providers }
                    .map { it.icon() },
            onLearnMoreClick = ::onLearnMoreClick,
            onBack = ::onBack,
        )

    private fun onBack() = navigationRouter.back()

    private fun onLearnMoreClick() = navigationRouter.replace(ExternalUrl(LEARN_MORE_URL))
}

private const val LEARN_MORE_URL = "https://support.zodl.com/article/26-swapping-into-zec"
