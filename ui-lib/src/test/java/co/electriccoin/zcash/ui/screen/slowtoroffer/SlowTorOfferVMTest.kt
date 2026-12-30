package co.electriccoin.zcash.ui.screen.slowtoroffer

import androidx.lifecycle.ViewModelStore
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.provider.IsSlowTorOfferAnsweredStorageProvider
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.common.repository.TorCheckState
import co.electriccoin.zcash.ui.common.usecase.AnswerSlowTorOfferUseCase
import co.electriccoin.zcash.ui.common.usecase.SlowTorOfferAnswer
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.torfailure.TorFailureArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.reflect.KClass
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SlowTorOfferVMTest {
    private val offered = MutableStateFlow(true)
    private val torState = MutableStateFlow(TorCheckState.IDLE)
    private val locked = MutableStateFlow(false)
    private var onTop: KClass<*> = SlowTorOfferArgs::class
    private val flag = mockk<IsSlowTorOfferAnsweredStorageProvider> { coEvery { get() } returns false }
    private val repository = mockk<SlowTorOfferRepository>(relaxed = true) { every { isOffered } returns offered }
    private val answer = mockk<AnswerSlowTorOfferUseCase>(relaxed = true)
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val commands = navigationRouter.recordCustomCommands { onTop }
    private val store = ViewModelStore()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun theFirstOfferCanOnlyTurnTorOffTemporarily() =
        runVmTest {
            val state = assertNotNull(vm().state.value)

            assertNull(state.turnOffForGoodButton)
            assertEquals(stringRes(R.string.torFailureSheet_turnOff), state.turnOffButton.text)
            assertEquals(ButtonStyle.DESTRUCTIVE1, state.turnOffButton.style)
            assertEquals(ButtonStyle.PRIMARY, state.keepButton.style)
        }

    @Test
    fun aLaterOfferCanTurnTorOffForGood() =
        runVmTest {
            coEvery { flag.get() } returns true
            val state = assertNotNull(vm().state.value)

            assertEquals(ButtonStyle.DESTRUCTIVE1, state.turnOffForGoodButton?.style)
        }

    @Test
    fun thereIsNoStateUntilTheFlagIsReadAndItIsReadOnce() =
        runVmTest {
            val stored = CompletableDeferred<Boolean>()
            coEvery { flag.get() } coAnswers { stored.await() }
            val vm = vm()
            assertNull(vm.state.value)

            stored.complete(false)
            runCurrent()
            val state = assertNotNull(vm.state.value)
            state.keepButton.onClick()
            advanceTimeBy(5.seconds)
            assertEquals(state, vm.state.value)
            coVerify(exactly = 1) { flag.get() }
        }

    @Test
    fun everyWayOutGivesItsAnswer() =
        runVmTest {
            coEvery { flag.get() } returns true
            val state = assertNotNull(vm().state.value)

            assertNotNull(state.turnOffForGoodButton).onClick()
            runCurrent()
            coVerify(exactly = 1) { answer(SlowTorOfferAnswer.TURN_OFF_FOR_GOOD) }
            state.turnOffButton.onClick()
            runCurrent()
            coVerify(exactly = 1) { answer(SlowTorOfferAnswer.TURN_OFF_FOR_SESSION) }
            state.keepButton.onClick()
            state.back.onBack()
            runCurrent()
            coVerify(exactly = 2) { answer(SlowTorOfferAnswer.KEEP_TOR) }
            assertEquals(emptyList(), commands, "only the end of the offer closes the sheet")
        }

    @Test
    fun theSheetClosesOnceTheOfferIsOver() =
        runVmTest {
            vm()
            advanceTimeBy(60.seconds)
            assertEquals(emptyList(), commands)

            offered.value = false
            runCurrent()
            assertEquals(BACK, commands)
        }

    @Test
    fun aRestoredSheetWithoutAnOfferCloses() =
        runVmTest {
            offered.value = false
            vm()
            assertEquals(BACK, commands)
        }

    @Test
    fun nothingElseIsPopped() =
        runVmTest {
            onTop = HomeArgs::class
            offered.value = false
            vm()
            advanceTimeBy(5.seconds)
            assertEquals(emptyList(), commands)
        }

    @Test
    fun aDroppedCloseIsRepeated() =
        runVmTest {
            every { navigationRouter.custom(any()) } returns Unit
            offered.value = false
            vm()
            val later = navigationRouter.recordCustomCommands { onTop }
            advanceTimeBy(1001.milliseconds)
            assertEquals(BACK, later)
        }

    @Test
    fun aFailingTorLeavesTheSheetForItsOwnSheetToReplace() =
        runVmTest {
            vm()
            torState.value = TorCheckState.FAILING
            offered.value = false
            advanceTimeBy(1.seconds)
            assertEquals(emptyList(), commands)

            onTop = TorFailureArgs::class
            advanceTimeBy(5.seconds)
            assertEquals(emptyList(), commands)
        }

    @Test
    fun aFailingTorWithoutASheetClosesAfterAWhile() =
        runVmTest {
            vm()
            torState.value = TorCheckState.FAILING
            offered.value = false
            advanceTimeBy(1999.milliseconds)
            assertEquals(emptyList(), commands)
            advanceTimeBy(2.milliseconds)
            assertEquals(BACK, commands)
        }

    @Test
    fun aLockClosesTheSheetOfAFailingTorAtOnce() =
        runVmTest {
            vm()
            torState.value = TorCheckState.FAILING
            offered.value = false
            runCurrent()
            locked.value = true
            runCurrent()
            assertEquals(BACK, commands)
        }

    /** Another navigation took the sheet away. */
    @Test
    fun aSheetThatIsGoneClosesItsOffer() =
        runVmTest {
            vm()
            verify(exactly = 0) { repository.onClosed() }
            store.clear()
            verify(exactly = 1) { repository.onClosed() }
        }

    /** The view model repeats its close until it is cleared, so it must be before the test waits for its coroutines. */
    private fun runVmTest(block: suspend TestScope.() -> Unit) =
        runTest {
            block()
            store.clear()
        }

    private fun TestScope.vm(): SlowTorOfferVM {
        val vm =
            SlowTorOfferVM(
                isSlowTorOfferAnsweredStorageProvider = flag,
                slowTorOfferRepository = repository,
                torFailureRepository = mockk { every { state } returns torState },
                appAccessLockProvider = mockk { every { isLocked } returns locked },
                answerSlowTorOffer = answer,
                navigationRouter = navigationRouter,
            )
        store.put("vm", vm)
        runCurrent()
        return vm
    }

    private companion object {
        val BACK = listOf<NavigationCommand>(NavigationCommand.Back)
    }
}
