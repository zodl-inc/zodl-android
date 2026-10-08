package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import io.mockk.mockk
import io.mockk.verifyOrder
import kotlin.test.Test

/**
 * [NavigateToSwapUseCase] starts every Swap session from a cleared swap state, because a back gesture on the Swap form
 * pops it without clearing, and only then starts the asset refresh and opens the form.
 */
class NavigateToSwapUseCaseTest {
    @Test
    fun clearsSwapStateBeforeRefreshingAssetsAndNavigating() {
        val swapRepository = mockk<SwapRepository>(relaxed = true)
        val navigationRouter = mockk<NavigationRouter>(relaxed = true)

        NavigateToSwapUseCase(swapRepository, navigationRouter)()

        verifyOrder {
            swapRepository.clear()
            swapRepository.requestRefreshAssets()
            navigationRouter.forward(SwapArgs)
        }
    }
}
