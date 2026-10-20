package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test

/**
 * [CancelSwapUseCase] pops back to the root; the swap session ends when the form leaves the back stack, see
 * [ObserveSwapSessionEndUseCase].
 */
class CancelSwapUseCaseTest {
    @Test
    fun returnsToRoot() {
        val navigationRouter = mockk<NavigationRouter>(relaxed = true)

        CancelSwapUseCase(navigationRouter)()

        verify(exactly = 1) { navigationRouter.backToRoot() }
    }
}
