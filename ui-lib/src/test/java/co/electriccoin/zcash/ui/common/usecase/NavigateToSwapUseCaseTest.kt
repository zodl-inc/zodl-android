package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlin.test.Test

/**
 * [NavigateToSwapUseCase] starts the asset refresh and opens the Swap form. It leaves the swap state alone:
 * the previous session ended when its form left the back stack, see [ObserveSwapSessionEndUseCase].
 */
class NavigateToSwapUseCaseTest {
    @Test
    fun refreshesAssetsAndNavigatesWithoutClearingSwapState() {
        val swapRepository = mockk<SwapRepository>(relaxed = true)
        val navigationRouter = mockk<NavigationRouter>(relaxed = true)

        NavigateToSwapUseCase(swapRepository, navigationRouter)()

        verify(exactly = 0) { swapRepository.clear() }
        verifyOrder {
            swapRepository.requestRefreshAssets()
            navigationRouter.forward(SwapArgs)
        }
    }
}
