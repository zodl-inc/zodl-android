package co.electriccoin.zcash.ui.screen.ohttpoptin

import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.usecase.OptOutOfOhttpUseCase
import co.electriccoin.zcash.ui.common.usecase.PersistServerSelectionUseCase
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.reflect.KClass
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class OhttpOptInVMTest {
    private val dispatcher = StandardTestDispatcher()
    private val persist = mockk<PersistServerSelectionUseCase>(relaxed = true)
    private val optOut = mockk<OptOutOfOhttpUseCase>(relaxed = true)
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private var screenOnTop: KClass<*> = OhttpOptInArgs::class
    private val commands = navigationRouter.recordCustomCommands { screenOnTop }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun createVm() = OhttpOptInVM(persist, optOut, navigationRouter)

    @Test
    fun turnOnSwitchesToPrivateAndCloses() =
        runTest(dispatcher) {
            createVm().state.value.onTurnOn()
            advanceUntilIdle()
            coVerify(exactly = 1) { persist.persistPrivate() }
            coVerify(exactly = 0) { optOut() }
            assertEquals(listOf<NavigationCommand>(NavigationCommand.Back), commands)
        }

    /** The back gesture pops the screen without telling the view model, which lives until the exit ends. */
    @Test
    fun aChoiceStoredAfterTheScreenLeftPopsNothingElse() =
        runTest(dispatcher) {
            screenOnTop = HomeArgs::class
            createVm().state.value.onTurnOn()
            createVm().state.value.onNotNow()
            advanceUntilIdle()
            coVerify(exactly = 1) { persist.persistPrivate() }
            coVerify(exactly = 1) { optOut() }
            assertTrue(commands.isEmpty())
            verify(exactly = 0) { navigationRouter.back() }
        }

    @Test
    fun notNowOptsOutForGoodAndCloses() =
        runTest(dispatcher) {
            createVm().state.value.onNotNow()
            advanceUntilIdle()
            coVerify(exactly = 1) { optOut() }
            coVerify(exactly = 0) { persist.persistPrivate() }
            assertEquals(listOf<NavigationCommand>(NavigationCommand.Back), commands)
        }

    @Test
    fun closingTheScreenKeepsTheWidget() =
        runTest(dispatcher) {
            createVm()
                .state.value.back
                .onBack()
            advanceUntilIdle()
            coVerify(exactly = 0) { optOut() }
            coVerify(exactly = 0) { persist.persistPrivate() }
            verify(exactly = 1) { navigationRouter.back() }
        }
}
