package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.pay.PayArgs
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [ObserveSwapSessionEndUseCase] ends the swap session when the Swap or Pay form leaves the back stack, and only
 * then: screens above the form leaving it keep the session.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ObserveSwapSessionEndUseCaseTest {
    private val routesLeft = MutableSharedFlow<Set<String>>(extraBufferCapacity = 64)
    private val navigationRouter =
        mockk<NavigationRouter> {
            every { observeRoutesLeftBackStack() } returns routesLeft
        }
    private val swapRepository = mockk<SwapRepository>(relaxed = true)

    private val useCase =
        ObserveSwapSessionEndUseCase(
            navigationRouter = navigationRouter,
            swapRepository = swapRepository,
        )

    @Test
    fun swapLeavingTheBackStackClearsTheSession() =
        runTest {
            backgroundScope.launch { useCase() }
            runCurrent()

            routesLeft.emit(setOf(SWAP))
            runCurrent()

            verify(exactly = 1) { swapRepository.clear() }
        }

    @Test
    fun payLeavingTheBackStackWithScreensAboveItClearsTheSession() =
        runTest {
            backgroundScope.launch { useCase() }
            runCurrent()

            routesLeft.emit(setOf(PAY, QUOTE))
            runCurrent()

            verify(exactly = 1) { swapRepository.clear() }
        }

    @Test
    fun otherRoutesLeavingTheBackStackKeepTheSession() =
        runTest {
            backgroundScope.launch { useCase() }
            runCurrent()

            routesLeft.emit(setOf(QUOTE))
            runCurrent()

            verify(exactly = 0) { swapRepository.clear() }
        }

    @Test
    fun watchesTheSwapAndPayForms() {
        assertEquals(setOf(SWAP, PAY), ObserveSwapSessionEndUseCase.SWAP_FORM_ROUTES)
    }

    private companion object {
        val SWAP = requireNotNull(SwapArgs::class.qualifiedName)
        val PAY = requireNotNull(PayArgs::class.qualifiedName)
        const val QUOTE = "quote"
    }
}
