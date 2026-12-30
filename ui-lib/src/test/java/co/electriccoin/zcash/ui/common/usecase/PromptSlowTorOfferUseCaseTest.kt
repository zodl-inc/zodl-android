package co.electriccoin.zcash.ui.common.usecase

import androidx.navigation.NavBackStackEntry
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.entryOf
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.ohttpunavailable.OhttpUnavailableArgs
import co.electriccoin.zcash.ui.screen.slowtoroffer.SlowTorOfferArgs
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class PromptSlowTorOfferUseCaseTest {
    private val ready = MutableStateFlow(false)
    private val offered = MutableStateFlow(false)
    private val foreground = MutableStateFlow(true)
    private val locked = MutableStateFlow(false)
    private val sending = MutableStateFlow(false)
    private var onTop: KClass<*> = HomeArgs::class
    private val routesLeft = MutableSharedFlow<Set<String>>(extraBufferCapacity = 1)
    private val navigationRouter =
        mockk<NavigationRouter>(relaxed = true) { every { observeRoutesLeftBackStack() } returns routesLeft }
    private val commands = navigationRouter.recordCustomCommands { onTop }
    private val repository =
        mockk<SlowTorOfferRepository> {
            every { isReadyToShow } returns ready
            every { isOffered } returns offered
            every { onPresented() } answers {
                ready.value.also {
                    if (it) offered.value = true
                    ready.value = false
                }
            }
            every { onClosed() } answers { offered.value = false }
        }

    @Test
    fun theSheetOpensOnceOnHome() =
        runTest {
            start()
            ready.value = true
            advanceTimeBy(5.seconds)

            assertEquals(listOf(OPEN), commands)
        }

    @Test
    fun nothingIsAskedWhileNothingIsReady() =
        runTest {
            start()
            advanceTimeBy(5.minutes)

            verify(exactly = 0) { navigationRouter.custom(any()) }
        }

    @Test
    fun theSheetWaitsForHomeAndTakesNobodysPlace() =
        runTest {
            onTop = OhttpUnavailableArgs::class
            start()
            ready.value = true
            advanceTimeBy(5.seconds)
            assertEquals(emptyList(), commands)
            verify(exactly = 0) { repository.onPresented() }

            onTop = HomeArgs::class
            routesLeft.emit(setOf("prompt"))
            runCurrent()
            assertEquals(listOf(OPEN), commands)
        }

    @Test
    fun theRouterIsNotAskedAgainWhileAnotherScreenStaysOnTop() =
        runTest {
            onTop = OhttpUnavailableArgs::class
            start()
            ready.value = true
            advanceTimeBy(5.minutes)
            verify(exactly = 1) { navigationRouter.custom(any()) }

            routesLeft.emit(setOf("a screen above it"))
            advanceTimeBy(5.minutes)
            verify(exactly = 2) { navigationRouter.custom(any()) }
            assertEquals(emptyList(), commands)
        }

    @Test
    fun aScreenThatLeavesWhileTheRouterIsAskedIsNotMissed() =
        runTest {
            val blocks = mutableListOf<(NavBackStackEntry?) -> NavigationCommand?>()
            every { navigationRouter.custom(capture(blocks)) } returns Unit
            start()
            ready.value = true
            runCurrent()

            routesLeft.emit(setOf("prompt"))
            assertNull(blocks.single().invoke(entryOf(OhttpUnavailableArgs::class)))
            runCurrent()
            assertEquals(OPEN, blocks.last().invoke(entryOf(HomeArgs::class)))
            assertEquals(2, blocks.size)
        }

    @Test
    fun theSheetStillOpensWhenThereWasNoScreenYet() =
        runTest {
            val blocks = mutableListOf<(NavBackStackEntry?) -> NavigationCommand?>()
            every { navigationRouter.custom(capture(blocks)) } returns Unit
            start()
            ready.value = true
            runCurrent()
            assertNull(blocks.single().invoke(null))

            advanceTimeBy(2.seconds)
            assertEquals(OPEN, blocks.last().invoke(entryOf(HomeArgs::class)))
        }

    @Test
    fun aDroppedCommandLeavesNoStateAndIsRepeated() =
        runTest {
            every { navigationRouter.custom(any()) } returns Unit
            start()
            ready.value = true
            advanceTimeBy(5.seconds)
            verify(exactly = 0) { repository.onPresented() }

            val later = navigationRouter.recordCustomCommands { onTop }
            advanceTimeBy(1.seconds)
            assertEquals(listOf(OPEN), later)
        }

    @Test
    fun anOfferThatIsNoLongerReadyWhenTheCommandRunsIsNotShown() =
        runTest {
            every { repository.onPresented() } returns false
            start()
            ready.value = true
            advanceTimeBy(5.seconds)

            assertEquals(emptyList(), commands)
        }

    @Test
    fun theSheetWaitsForAnUnlockedForegroundAppWithoutASend() =
        runTest {
            start()
            for ((flow, blocked) in listOf(locked to true, sending to true, foreground to false)) {
                val before = commands.size
                flow.value = blocked
                ready.value = true
                advanceTimeBy(5.seconds)
                assertEquals(before, commands.size)

                flow.value = !blocked
                runCurrent()
                assertEquals(before + 1, commands.size)
                offered.value = false
                runCurrent()
            }
        }

    @Test
    fun aLockOrASendClosesAnOpenOffer() =
        runTest {
            start()
            for ((index, blocker) in listOf(locked, sending).withIndex()) {
                offered.value = true
                runCurrent()
                verify(exactly = index) { repository.onClosed() }

                blocker.value = true
                runCurrent()
                verify(exactly = index + 1) { repository.onClosed() }
                blocker.value = false
                runCurrent()
            }
        }

    private fun TestScope.start() {
        val prompt =
            PromptSlowTorOfferUseCase(
                slowTorOfferRepository = repository,
                getSendInProgress = mockk { every { observe() } returns sending },
                applicationStateProvider = mockk { every { isInForeground } returns foreground },
                appAccessLockProvider = mockk { every { isLocked } returns locked },
                navigationRouter = navigationRouter,
            )
        backgroundScope.launch { prompt() }
        runCurrent()
    }

    private companion object {
        val OPEN: NavigationCommand = NavigationCommand.Forward(listOf(SlowTorOfferArgs))
    }
}
