package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.pay.PayArgs
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [ClearSwapSessionUseCase] ends the swap session of the Swap and Pay forms, which are the routes it watches.
 */
class ClearSwapSessionUseCaseTest {
    @Test
    fun clearsTheSwapState() {
        val swapRepository = mockk<SwapRepository>(relaxed = true)

        ClearSwapSessionUseCase(swapRepository)()

        verify(exactly = 1) { swapRepository.clear() }
    }

    @Test
    fun watchesTheSwapAndPayForms() {
        assertEquals(
            setOf(SwapArgs::class.qualifiedName, PayArgs::class.qualifiedName),
            ClearSwapSessionUseCase.SWAP_FORM_ROUTES
        )
    }
}
