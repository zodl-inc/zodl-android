package co.electriccoin.zcash.ui.common.usecase

import androidx.navigation.NavBackStackEntry
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.privateconnection.RequestHealthDetection
import co.electriccoin.zcash.ui.common.provider.AppAccessLockProvider
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.repository.AutomaticServerRepository
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.common.repository.TorFailureRepository
import co.electriccoin.zcash.ui.entryOf
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.ohttpunavailable.OhttpUnavailableArgs
import co.electriccoin.zcash.ui.screen.slowtoroffer.SlowTorOfferArgs
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ObserveOhttpUnavailablePromptUseCaseTest {
    private val unavailable = MutableStateFlow(false)
    private val foreground = MutableStateFlow(true)
    private val locked = MutableStateFlow(false)
    private val sendInProgress = MutableStateFlow(false)
    private val isConfirmed = MutableStateFlow(true)
    private val isSlowTorOffered = MutableStateFlow(false)
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)

    private var detection = true
    private val useCase =
        ObserveOhttpUnavailablePromptUseCase(
            automaticServerRepository =
                mockk<AutomaticServerRepository> {
                    every { ohttpUnavailable } returns unavailable
                },
            getSendInProgress = mockk { every { observe() } returns sendInProgress },
            applicationStateProvider = mockk<ApplicationStateProvider> { every { isInForeground } returns foreground },
            appAccessLockProvider = mockk<AppAccessLockProvider> { every { isLocked } returns locked },
            navigationRouter = navigationRouter,
            requestHealthDetection = RequestHealthDetection { detection },
            torFailureRepository = mockk<TorFailureRepository> { every { isOhttpOutageConfirmed } returns isConfirmed },
            slowTorOfferRepository = mockk<SlowTorOfferRepository> { every { isOffered } returns isSlowTorOffered },
        )

    /**
     * The unavailable prompt is shown once per outage episode. Backgrounding/foregrounding
     * during the same episode does not repeat it. Recovery ends the episode.
     */
    @Test
    fun opensThePromptOncePerOutageEpisode() =
        runTest {
            backgroundScope.launch { useCase() }
            runCurrent()
            verify(exactly = 0) { navigationRouter.custom(any()) }

            unavailable.value = true
            runCurrent()
            verify(exactly = 1) { navigationRouter.custom(any()) }

            foreground.value = false
            foreground.value = true
            runCurrent()
            verify(exactly = 1) { navigationRouter.custom(any()) }

            // Recovery closes the prompt (one more navigation) and ends the episode; the next outage opens it again.
            unavailable.value = false
            runCurrent()
            verify(exactly = 2) { navigationRouter.custom(any()) }
            unavailable.value = true
            runCurrent()
            verify(exactly = 3) { navigationRouter.custom(any()) }
        }

    /** The prompt only pops itself: a send flow pushed above it must not be popped by a recovery. */
    @Test
    fun recoveryClosesThePromptOnlyWhenItIsOnTop() =
        runTest {
            val commands = mutableListOf<(NavBackStackEntry?) -> NavigationCommand?>()
            every { navigationRouter.custom(capture(commands)) } returns Unit
            backgroundScope.launch { useCase() }
            unavailable.value = true
            runCurrent()
            unavailable.value = false
            runCurrent()

            assertEquals(2, commands.size)
            // Nothing on screen (or something else on top): the recovery pops nothing.
            assertNull(commands.last().invoke(null))
        }

    @Test
    fun anOutageConfirmedInTheBackgroundPromptsOnceTheAppIsBack() =
        runTest {
            foreground.value = false
            backgroundScope.launch { useCase() }
            unavailable.value = true
            runCurrent()
            verify(exactly = 0) { navigationRouter.custom(any()) }

            foreground.value = true
            runCurrent()
            verify(exactly = 1) { navigationRouter.custom(any()) }
        }

    @Test
    fun theLockScreenHoldsThePromptBack() =
        runTest {
            locked.value = true
            backgroundScope.launch { useCase() }
            unavailable.value = true
            runCurrent()
            verify(exactly = 0) { navigationRouter.custom(any()) }

            locked.value = false
            runCurrent()
            verify(exactly = 1) { navigationRouter.custom(any()) }
        }

    @Test
    fun aSendOrSigningFlowInProgressHoldsThePromptBack() =
        runTest {
            sendInProgress.value = true
            backgroundScope.launch { useCase() }
            unavailable.value = true
            runCurrent()
            verify(exactly = 0) { navigationRouter.custom(any()) }

            sendInProgress.value = false
            runCurrent()
            verify(exactly = 1) { navigationRouter.custom(any()) }
        }

    /** MOB-1934: a failing Tor breaks the private connection too, so the prompt waits for the Tor check. */
    @Test
    fun anOutageThatTorMayExplainHoldsThePromptBack() =
        runTest {
            isConfirmed.value = false
            backgroundScope.launch { useCase() }
            unavailable.value = true
            runCurrent()
            verify(exactly = 0) { navigationRouter.custom(any()) }

            isConfirmed.value = true
            runCurrent()
            verify(exactly = 1) { navigationRouter.custom(any()) }
        }

    @Test
    fun anOpenOfferToTurnOffASlowTorHoldsThePromptBack() =
        runTest {
            isSlowTorOffered.value = true
            backgroundScope.launch { useCase() }
            unavailable.value = true
            runCurrent()
            verify(exactly = 0) { navigationRouter.custom(any()) }

            isSlowTorOffered.value = false
            runCurrent()
            verify(exactly = 1) { navigationRouter.custom(any()) }
        }

    @Test
    fun aDroppedPromptIsRepeatedUntilOneIsDecided() =
        runTest {
            val blocks = mutableListOf<(NavBackStackEntry?) -> NavigationCommand?>()
            every { navigationRouter.custom(capture(blocks)) } returns Unit
            backgroundScope.launch { useCase() }
            unavailable.value = true
            runCurrent()
            advanceTimeBy(2.seconds)
            runCurrent()
            assertEquals(3, blocks.size)

            assertNull(blocks.last().invoke(entryOf(SlowTorOfferArgs::class)))
            assertEquals(OPEN, blocks.last().invoke(entryOf(HomeArgs::class)))
            assertNull(blocks.first().invoke(entryOf(HomeArgs::class)), "a late command must not open a second one")
            advanceTimeBy(60.seconds)
            assertEquals(3, blocks.size)
        }

    @Test
    fun aRepeatedPromptWaitsForASendThatHasStartedSince() =
        runTest {
            backgroundScope.launch { useCase() }
            unavailable.value = true
            runCurrent()
            sendInProgress.value = true
            advanceTimeBy(60.seconds)
            verify(exactly = 1) { navigationRouter.custom(any()) }

            sendInProgress.value = false
            runCurrent()
            verify(exactly = 2) { navigationRouter.custom(any()) }
        }

    @Test
    fun aPromptThatRunsAfterTheOutageIsOverDoesNotOpen() =
        runTest {
            val blocks = mutableListOf<(NavBackStackEntry?) -> NavigationCommand?>()
            every { navigationRouter.custom(capture(blocks)) } returns Unit
            backgroundScope.launch { useCase() }
            unavailable.value = true
            runCurrent()
            unavailable.value = false
            runCurrent()

            assertNull(blocks.first().invoke(entryOf(HomeArgs::class)))
        }

    @Test
    fun aPromptThatIsStillOpenIsNotStacked() =
        runTest {
            val commands = navigationRouter.recordCustomCommands { OhttpUnavailableArgs::class }
            backgroundScope.launch { useCase() }
            unavailable.value = true
            advanceTimeBy(60.seconds)

            assertEquals(emptyList(), commands)
            verify(exactly = 1) { navigationRouter.custom(any()) }
        }

    @Test
    fun thePromptIsOpenedAsAForwardNavigationFromAnyScreen() =
        runTest {
            val block = slot<(androidx.navigation.NavBackStackEntry?) -> NavigationCommand?>()
            every { navigationRouter.custom(capture(block)) } returns Unit
            backgroundScope.launch { useCase() }
            unavailable.value = true
            runCurrent()

            assertEquals(OPEN, block.captured(null))
        }

    /** Without the request-health detection (release builds) the prompt behaves as before: recovery leaves it open. */
    @Test
    fun recoveryDoesNotCloseThePromptWithoutTheRequestHealthDetection() =
        runTest {
            detection = false
            backgroundScope.launch { useCase() }
            unavailable.value = true
            runCurrent()
            verify(exactly = 1) { navigationRouter.custom(any()) }

            unavailable.value = false
            runCurrent()

            verify(exactly = 1) { navigationRouter.custom(any()) }
        }

    private companion object {
        val OPEN: NavigationCommand = NavigationCommand.Forward(listOf(OhttpUnavailableArgs))
    }
}
