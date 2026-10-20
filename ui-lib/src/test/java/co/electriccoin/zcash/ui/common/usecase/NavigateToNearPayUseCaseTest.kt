package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.pay.PayArgs
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlin.test.Test

/**
 * [NavigateToNearPayUseCase] starts the asset refresh and opens the Pay form. It leaves the swap state alone:
 * the previous session ended when its form left the back stack, see [ObserveSwapSessionEndUseCase].
 */
class NavigateToNearPayUseCaseTest {
    @Test
    fun refreshesAssetsAndNavigatesWithoutClearingSwapState() {
        val swapRepository = mockk<SwapRepository>(relaxed = true)
        val navigationRouter = mockk<NavigationRouter>(relaxed = true)

        NavigateToNearPayUseCase(swapRepository, navigationRouter)()

        verify(exactly = 0) { swapRepository.clear() }
        verifyOrder {
            swapRepository.requestRefreshAssets()
            navigationRouter.forward(PayArgs)
        }
    }
}
