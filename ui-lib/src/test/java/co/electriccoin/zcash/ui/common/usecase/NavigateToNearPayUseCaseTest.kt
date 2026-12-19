package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.pay.PayArgs
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

/**
 * [NavigateToNearPayUseCase] starts the asset refresh and opens the Pay form. It leaves the swap state alone:
 * the previous session ended when its form left the back stack, see [ObserveSwapSessionEndUseCase].
 */
class NavigateToNearPayUseCaseTest {
    private val swapRepository = mockk<SwapRepository>(relaxed = true)
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)

    @Test
    fun refreshesAssetsAndNavigatesWithoutClearingSwapState() =
        runTest {
            navigateToNearPay(isRejected = false)

            verify(exactly = 0) { swapRepository.clear() }
            verifyOrder {
                swapRepository.requestRefreshAssets()
                navigationRouter.forward(PayArgs)
            }
        }

    @Test
    fun anAccountThatCannotSpendDoesNotOpenTheForm() =
        runTest {
            navigateToNearPay(isRejected = true)

            verify(exactly = 0) { swapRepository.requestRefreshAssets() }
            verify(exactly = 0) { navigationRouter.forward(*anyVararg()) }
        }

    private suspend fun navigateToNearPay(isRejected: Boolean) =
        NavigateToNearPayUseCase(
            swapRepository = swapRepository,
            navigationRouter = navigationRouter,
            rejectIfSelectedAccountCannotSpend =
                mockk<RejectIfSelectedAccountCannotSpendUseCase> {
                    coEvery { this@mockk.invoke(any()) } returns isRejected
                },
        )()
}
