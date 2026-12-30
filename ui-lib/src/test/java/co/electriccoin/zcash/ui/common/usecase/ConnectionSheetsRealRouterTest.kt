package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.BaseNavigationCommand
import co.electriccoin.zcash.ui.CustomNavigationCommand
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.NavigationRouterImpl
import co.electriccoin.zcash.ui.common.privateconnection.RequestHealthDetection
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.entryOf
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.more.MoreArgs
import co.electriccoin.zcash.ui.screen.ohttpunavailable.OhttpUnavailableArgs
import co.electriccoin.zcash.ui.screen.slowtoroffer.SlowTorOfferArgs
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * The connection sheets through the real [NavigationRouterImpl] and a navigation host that needs time for each command:
 * the router loses whatever is sent meanwhile.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionSheetsRealRouterTest {
    private val dispatcher = StandardTestDispatcher()
    private val backStack = MutableStateFlow(listOf<Any>(HomeArgs))
    private val seenStacks = mutableListOf<List<Any>>()
    private val unavailable = MutableStateFlow(false)
    private val offered = MutableStateFlow(false)
    private val ready = MutableStateFlow(false)
    private val repository =
        mockk<SlowTorOfferRepository> {
            every { isOffered } returns offered
            every { isReadyToShow } returns ready
            every { onPresented() } answers {
                offered.value = true
                ready.value = false
                true
            }
        }
    private lateinit var router: NavigationRouter

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        router = NavigationRouterImpl()
    }

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun theOutagePromptOpensOnceAndOnlyAfterTheSlowTorSheetIsGone() {
        for (isBackFirst in listOf(true, false)) {
            for (commandTime in listOf(0.milliseconds, 300.milliseconds, 1500.milliseconds)) {
                runTest(dispatcher) {
                    openOutageUnderOffer(commandTime)

                    if (isBackFirst) router.back()
                    offered.value = false
                    runCurrent()
                    if (!isBackFirst) closeSheet()
                    advanceTimeBy(1.minutes)

                    val case = "back first: $isBackFirst, command takes $commandTime"
                    assertEquals(
                        listOf(
                            listOf(HomeArgs, SlowTorOfferArgs),
                            listOf(HomeArgs),
                            listOf(HomeArgs, OhttpUnavailableArgs)
                        ),
                        seenStacks,
                        case
                    )
                }
            }
        }
    }

    @Test
    fun theSlowTorSheetOpensOnceTheScreenAboveHomeIsClosed() =
        runTest(dispatcher) {
            backStack.value = listOf(HomeArgs, MoreArgs)
            startNavigationHost(300.milliseconds)
            backgroundScope.launch { slowTorPrompt()() }
            ready.value = true
            advanceTimeBy(1.minutes)
            assertEquals(listOf(HomeArgs, MoreArgs), backStack.value)

            router.back()
            advanceTimeBy(3.seconds)
            assertEquals(listOf(HomeArgs, SlowTorOfferArgs), backStack.value)
        }

    private fun TestScope.openOutageUnderOffer(commandTime: Duration) {
        backStack.value = listOf(HomeArgs, SlowTorOfferArgs)
        seenStacks.clear()
        offered.value = true
        unavailable.value = true
        startNavigationHost(commandTime)
        backgroundScope.launch { outagePrompt()() }
        advanceTimeBy(1.minutes)
        assertEquals(listOf(HomeArgs, SlowTorOfferArgs), backStack.value)
    }

    /** As the sheet does it: a lost command is sent again. */
    private suspend fun closeSheet() {
        while (SlowTorOfferArgs in backStack.value) {
            router.back()
            delay(2.seconds)
        }
    }

    private fun TestScope.startNavigationHost(commandTime: Duration) {
        backgroundScope.launch {
            router.observePipeline().collect { command ->
                delay(commandTime)
                execute(command)
            }
        }
        backgroundScope.launch {
            backStack.collect { stack ->
                seenStacks += stack
                router.onBackStackChanged(stack.map { it::class.simpleName })
            }
        }
        runCurrent()
    }

    private fun execute(command: BaseNavigationCommand) {
        when (command) {
            is CustomNavigationCommand -> command.block(entryOf(backStack.value.last()::class))?.let(::execute)
            is NavigationCommand.Back -> backStack.update { it.dropLast(1) }
            is NavigationCommand.Forward -> backStack.update { it + command.routes }
            else -> error("Unexpected $command")
        }
    }

    private fun outagePrompt() =
        ObserveOhttpUnavailablePromptUseCase(
            automaticServerRepository = mockk { every { ohttpUnavailable } returns unavailable },
            getSendInProgress = mockk { every { observe() } returns MutableStateFlow(false) },
            applicationStateProvider = mockk { every { isInForeground } returns MutableStateFlow(true) },
            appAccessLockProvider = mockk { every { isLocked } returns MutableStateFlow(false) },
            navigationRouter = router,
            requestHealthDetection = RequestHealthDetection { false },
            torFailureRepository = mockk { every { isOhttpOutageConfirmed } returns MutableStateFlow(true) },
            slowTorOfferRepository = repository,
        )

    private fun slowTorPrompt() =
        PromptSlowTorOfferUseCase(
            slowTorOfferRepository = repository,
            getSendInProgress = mockk { every { observe() } returns MutableStateFlow(false) },
            applicationStateProvider = mockk { every { isInForeground } returns MutableStateFlow(true) },
            appAccessLockProvider = mockk { every { isLocked } returns MutableStateFlow(false) },
            navigationRouter = router,
        )
}
