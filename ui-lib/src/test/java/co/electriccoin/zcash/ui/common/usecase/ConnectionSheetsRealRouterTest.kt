package co.electriccoin.zcash.ui.common.usecase

import androidx.lifecycle.ViewModelStore
import co.electriccoin.zcash.ui.BaseNavigationCommand
import co.electriccoin.zcash.ui.CustomNavigationCommand
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.NavigationRouterImpl
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.privateconnection.RequestHealthDetection
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.TorConnectionProbe
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.TorCheckState
import co.electriccoin.zcash.ui.common.repository.TorFailureRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatusTestBase
import co.electriccoin.zcash.ui.common.repository.walletConnectionStatusFlow
import co.electriccoin.zcash.ui.entryOf
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.more.MoreArgs
import co.electriccoin.zcash.ui.screen.ohttpunavailable.OhttpUnavailableArgs
import co.electriccoin.zcash.ui.screen.torfailure.TorFailureArgs
import co.electriccoin.zcash.ui.screen.torfailure.TorFailureVM
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.testTimeSource
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * The connection sheets through the real [NavigationRouterImpl] and a navigation host that needs time for each command:
 * the router loses whatever is sent meanwhile.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionSheetsRealRouterTest : WalletConnectionStatusTestBase() {
    private val dispatcher = StandardTestDispatcher()
    private val backStack = MutableStateFlow(listOf<Any>(HomeArgs))
    private val seenStacks = mutableListOf<List<Any>>()
    private val commands = mutableListOf<BaseNavigationCommand>()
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

    private val status = MutableStateFlow<WalletConnectionStatus>(WalletConnectionStatus.Pending)
    private val locked = MutableStateFlow(false)
    private var probeResult = TorConnectionProbe.Result.FAILS
    private val torProvider =
        mockk<IsTorEnabledStorageProvider> {
            every { observe() } returns torEnabled
            coEvery { store(any()) } answers { torEnabled.value = firstArg() }
        }
    private val torFailureRepository =
        TorFailureRepositoryImpl(
            isTorEnabledStorageProvider = torProvider,
            networkConnectivityProvider = mockk { every { observeNetworkState() } returns network },
            walletConnectionStatusRepository =
                mockk { every { this@mockk.status } returns this@ConnectionSheetsRealRouterTest.status },
            automaticServerRepository = mockk { every { ohttpUnavailable } returns unavailable },
            applicationStateProvider = mockk { every { isInForeground } returns foreground },
            torConnectionProbe =
                object : TorConnectionProbe {
                    override suspend fun probe(): TorConnectionProbe.Result {
                        delay(3.seconds)
                        return probeResult
                    }
                },
        )
    private val slowTorOfferRepository =
        SlowTorOfferRepositoryImpl(
            walletSnapshotDataSource = mockk { every { observe() } returns snapshots },
            isTorEnabledStorageProvider = torProvider,
            networkConnectivityProvider = mockk { every { observeNetworkState() } returns network },
            applicationStateProvider = mockk { every { isInForeground } returns foreground },
            torFailureRepository = torFailureRepository,
            automaticServerRepository = mockk { every { ohttpUnavailable } returns unavailable },
            transactionRepository = mockk { every { transactions } returns MutableStateFlow(null) },
        )
    private val sheetStore = ViewModelStore()
    private var sheet: TorFailureVM? = null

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
                            listOf(HomeArgs, TorFailureArgs),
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
            assertEquals(listOf(HomeArgs, TorFailureArgs), backStack.value)
        }

    @Test
    fun aTorThatFailsUnderTheOpenSlowSheetKeepsItUntilTheRecovery() =
        runSheetTest { assertFailureKeepsTheSlowSheet() }

    @Test
    fun aTorThatFailsUnderTheOpenSlowSheetKeepsItAlsoWithASlowNavigation() =
        runSheetTest(commandTime = 300.milliseconds) { assertFailureKeepsTheSlowSheet() }

    private suspend fun TestScope.assertFailureKeepsTheSlowSheet() {
        at(62_000)
        assertEquals(OPEN, seenStacks)
        val opened = sheet
        assertNull(torFailureRepository.prompt.first())

        at(100_000)
        assertEquals(TorCheckState.FAILING, torFailureRepository.state.first())
        assertFalse(slowTorOfferRepository.isOffered.first())
        assertEquals(OPEN, seenStacks)
        assertSame(opened, sheet)
        assertFalse(commands.any { it is NavigationCommand.Back || it is NavigationCommand.Replace })

        probeResult = TorConnectionProbe.Result.WORKS
        snapshots.value = reachedSyncing
        at(110_000)
        assertEquals(OPEN + listOf(listOf(HomeArgs)), seenStacks)
    }

    @Test
    fun aLockClosesTheSheetAndTheFailureOpensItAgain() =
        runSheetTest {
            at(100_000)
            locked.value = true
            at(110_000)
            assertEquals(OPEN + listOf(listOf(HomeArgs)), seenStacks)

            locked.value = false
            at(120_000)
            assertEquals(OPEN + OPEN, seenStacks)
        }

    @Test
    fun aSwipedStartShowsNoSecondSheetWhenItFails() =
        runSheetTest {
            at(62_000)
            currentSheet().back.onBack()
            at(300_000)
            assertEquals(TorCheckState.FAILING, torFailureRepository.state.first())
            assertEquals(OPEN + listOf(listOf(HomeArgs)), seenStacks)

            snapshots.value = reachedSyncing
            at(310_000)
            assertEquals(TorCheckState.FAILING, torFailureRepository.state.first())
            assertEquals(OPEN + listOf(listOf(HomeArgs)), seenStacks, "a server is reached")

            probeResult = TorConnectionProbe.Result.WORKS
            at(500_000)
            assertEquals(TorCheckState.IDLE, torFailureRepository.state.first())
            assertEquals(OPEN + listOf(listOf(HomeArgs)), seenStacks, "Tor works")
        }

    @Test
    fun aRetryOfAStartingTorGivesItAFullMinute() =
        runSheetTest {
            probeResult = TorConnectionProbe.Result.WORKS
            at(62_000)
            currentSheet().retryButton.onClick()
            at(121_000)
            assertEquals(OPEN + listOf(listOf(HomeArgs)), seenStacks)
            at(124_000)
            assertEquals(OPEN + OPEN, seenStacks)
        }

    @Test
    fun aRetryAfterAnEarlierSwipeEndsTheQuiet() =
        runSheetTest(snapshot = reachedSyncing) {
            at(62_000)
            currentSheet().back.onBack()
            at(200_000)
            assertEquals(OPEN + listOf(listOf(HomeArgs)), seenStacks, "a slow sync is quiet")

            snapshots.value = disconnected
            at(260_000)
            assertEquals(OPEN + OPEN, seenStacks, "a failure is not")
            probeResult = TorConnectionProbe.Result.WORKS
            snapshots.value = reachedSyncing
            currentSheet().retryButton.onClick()
            at(318_000)
            assertEquals(OPEN + OPEN + listOf(listOf(HomeArgs)), seenStacks)
            at(325_000)
            assertEquals(OPEN + OPEN + OPEN, seenStacks)
        }

    @Test
    fun turningTorOffClosesTheSheetForGood() =
        runSheetTest {
            at(62_000)
            currentSheet().turnOffButton.onClick()
            at(600_000)
            assertFalse(torEnabled.value)
            assertEquals(OPEN + listOf(listOf(HomeArgs)), seenStacks)
        }

    private fun currentSheet() = assertNotNull(sheet).state.value

    /** Both real repositories and prompts, and the view model of the sheet for as long as it is on the back stack. */
    private fun runSheetTest(
        commandTime: Duration = 0.milliseconds,
        snapshot: WalletSnapshot = staleSyncing,
        block: suspend TestScope.() -> Unit
    ) = runTest(dispatcher) {
        torEnabled.value = true
        snapshots.value = snapshot
        backgroundScope.launch {
            walletConnectionStatusFlow(snapshots, network, torEnabled, foreground, testTimeSource)
                .collect { status.value = it }
        }
        torFailureRepository.scope = backgroundScope
        torFailureRepository.init()
        slowTorOfferRepository.scope = backgroundScope
        slowTorOfferRepository.timeSource = testTimeSource
        slowTorOfferRepository.init()
        startNavigationHost(commandTime)
        backgroundScope.launch { backStack.collect { followSheet(isOpen = TorFailureArgs in it) } }
        backgroundScope.launch { torFailurePrompt()() }
        backgroundScope.launch { slowTorPrompt(slowTorOfferRepository)() }
        runCurrent()
        try {
            block()
        } finally {
            followSheet(isOpen = false)
        }
    }

    private fun followSheet(isOpen: Boolean) {
        if (!isOpen) {
            sheetStore.clear()
            sheet = null
        } else if (sheet == null) {
            sheet = sheetViewModel().also { sheetStore.put("sheet", it) }
        }
    }

    private fun sheetViewModel() =
        TorFailureVM(
            isTorEnabledStorageProvider = torProvider,
            synchronizerProvider = mockk(relaxed = true),
            torFailureRepository = torFailureRepository,
            slowTorOfferRepository = slowTorOfferRepository,
            getSendInProgress = noSend(),
            appAccessLockProvider = mockk { every { isLocked } returns locked },
            navigationRouter = router,
            getPrivateConnectionInUse = mockk { every { observe() } returns MutableStateFlow(false) },
        )

    private fun torFailurePrompt() =
        PromptTorFailureUseCase(
            torFailureRepository = torFailureRepository,
            getSendInProgress = noSend(),
            applicationStateProvider = mockk { every { isInForeground } returns foreground },
            appAccessLockProvider = mockk { every { isLocked } returns locked },
            navigationRouter = router,
        )

    private fun noSend() =
        mockk<GetSendInProgressUseCase> {
            every { observe() } returns MutableStateFlow(false)
            coEvery { this@mockk.invoke() } returns false
        }

    private fun TestScope.openOutageUnderOffer(commandTime: Duration) {
        backStack.value = listOf(HomeArgs, TorFailureArgs)
        seenStacks.clear()
        offered.value = true
        unavailable.value = true
        startNavigationHost(commandTime)
        backgroundScope.launch { outagePrompt()() }
        advanceTimeBy(1.minutes)
        assertEquals(listOf(HomeArgs, TorFailureArgs), backStack.value)
    }

    /** As the sheet does it: a lost command is sent again. */
    private suspend fun closeSheet() {
        while (TorFailureArgs in backStack.value) {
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
        commands += command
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

    private fun slowTorPrompt(offers: SlowTorOfferRepository = repository) =
        PromptSlowTorOfferUseCase(
            slowTorOfferRepository = offers,
            getSendInProgress = mockk { every { observe() } returns MutableStateFlow(false) },
            applicationStateProvider = mockk { every { isInForeground } returns MutableStateFlow(true) },
            appAccessLockProvider = mockk { every { isLocked } returns locked },
            navigationRouter = router,
        )

    private companion object {
        val OPEN = listOf(listOf<Any>(HomeArgs), listOf(HomeArgs, TorFailureArgs))
    }
}
