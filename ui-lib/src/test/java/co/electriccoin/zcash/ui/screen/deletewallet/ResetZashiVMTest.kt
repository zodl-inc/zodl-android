package co.electriccoin.zcash.ui.screen.deletewallet

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.usecase.ErrorMapperUseCase
import co.electriccoin.zcash.ui.design.util.BackNavigation
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertIs

/**
 * [ResetZashiVM] lets back pop the screen with a predictive back preview, and blocks back, the toolbar arrow
 * included, while the reset runs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ResetZashiVMTest {
    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun backPopsWhileIdle() =
        runTest {
            val router = mockk<NavigationRouter>(relaxed = true)
            val vm = createVm(resetZashi = mockk(relaxed = true), router = router)

            val back =
                vm.state
                    .first()
                    .content
                    ?.back
            assertIs<BackNavigation.PredictiveBack>(back)
            back.onBack()

            verify(exactly = 1) { router.back() }
        }

    @Test
    fun backIsBlockedWhileTheResetRuns() =
        runTest {
            val resetGate = CompletableDeferred<Unit>()
            val resetZashi = mockk<ResetZashiUseCase> { coEvery { this@mockk(any()) } coAnswers { resetGate.await() } }
            val router = mockk<NavigationRouter>(relaxed = true)
            val vm = createVm(resetZashi = resetZashi, router = router)

            vm.state
                .first()
                .content
                ?.buttonState
                ?.onClick
                ?.invoke()
            val dialog =
                requireNotNull(
                    vm.state
                        .first { it.content?.confirmationDialog != null }
                        .content
                        ?.confirmationDialog
                )
            dialog.primaryAction.onClick()
            val resetting = vm.state.first { it.content?.back is BackNavigation.BackHandler }
            resetting.content
                ?.back
                ?.onBack
                ?.invoke()
            runCurrent()

            verify(exactly = 0) { router.back() }

            resetGate.complete(Unit)
            advanceUntilIdle()
            assertIs<BackNavigation.PredictiveBack>(
                vm.state
                    .first()
                    .content
                    ?.back
            )
        }

    private fun createVm(
        resetZashi: ResetZashiUseCase,
        router: NavigationRouter
    ) = ResetZashiVM(
        navigationRouter = router,
        resetZashi = resetZashi,
        errorStateMapper = mockk<ErrorMapperUseCase>(relaxed = true),
    )
}
