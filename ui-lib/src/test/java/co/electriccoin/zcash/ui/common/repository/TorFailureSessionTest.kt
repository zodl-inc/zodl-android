package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.provider.TorConnectionProbe
import co.electriccoin.zcash.ui.common.provider.TorConnectionProbe.Result
import co.electriccoin.zcash.ui.common.usecase.GetSendInProgressUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveOhttpUnavailablePromptUseCase
import co.electriccoin.zcash.ui.common.usecase.PromptTorFailureUseCase
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.ohttpunavailable.OhttpUnavailableArgs
import co.electriccoin.zcash.ui.screen.torfailure.TorFailureArgs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/** MOB-1934: [walletConnectionStatusFlow], [TorFailureRepositoryImpl] and both connection prompts working together. */
@OptIn(ExperimentalCoroutinesApi::class)
class TorFailureSessionTest : WalletConnectionStatusTestBase() {
    private val status = MutableStateFlow<WalletConnectionStatus>(WalletConnectionStatus.Pending)
    private val ohttpUnavailable = MutableStateFlow(false)
    private var probeResult = Result.FAILS
    private var isRelayDown = true
    private var onTop: KClass<*> = HomeArgs::class
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val commands = navigationRouter.recordCustomCommands { onTop }

    private val automaticServerRepository =
        mockk<AutomaticServerRepository> {
            every { this@mockk.ohttpUnavailable } returns this@TorFailureSessionTest.ohttpUnavailable
            every { isTransactionInProgress } returns MutableStateFlow(false)
            coEvery { recheckOhttpOutage() } answers { isRelayDown }
        }
    private val applicationState = mockk<ApplicationStateProvider> { every { isInForeground } returns foreground }

    private val repository =
        TorFailureRepositoryImpl(
            isTorEnabledStorageProvider = mockk { every { observe() } returns torEnabled },
            networkConnectivityProvider = mockk { every { observeNetworkState() } returns network },
            walletConnectionStatusRepository =
                mockk { every { this@mockk.status } returns this@TorFailureSessionTest.status },
            automaticServerRepository = automaticServerRepository,
            applicationStateProvider = applicationState,
            torConnectionProbe =
                object : TorConnectionProbe {
                    override suspend fun probe(): Result {
                        delay(30.seconds)
                        return probeResult
                    }
                },
        )

    @Test
    fun `an outage in the middle of a sync opens only the Tor sheet when Tor is what fails`() =
        runTest {
            startSession()
            at(100_000)
            ohttpUnavailable.value = true
            at(129_999)
            assertEquals(emptyList(), commands)

            at(130_000)
            assertEquals(listOf(TOR_SHEET), commands)
            at(600_000)
            assertEquals(listOf(TOR_SHEET), commands)
        }

    @Test
    fun `an outage in the middle of a sync opens only the private connection sheet when Tor works`() =
        runTest {
            probeResult = Result.WORKS
            startSession()
            at(100_000)
            ohttpUnavailable.value = true
            at(129_999)
            assertEquals(emptyList(), commands)

            at(134_999)
            assertEquals(emptyList(), commands, "one failed relay check is not enough")

            at(135_000)
            assertEquals(listOf(OHTTP_SHEET), commands)
            at(600_000)
            assertEquals(listOf(OHTTP_SHEET), commands)
        }

    @Test
    fun `a launch without a server opens the Tor sheet when the server is blamed`() =
        runTest {
            startSession(snapshot = staleSyncing)
            at(74_999)
            assertEquals(emptyList(), commands)
            at(75_000)
            assertEquals(listOf(TOR_SHEET), commands)
        }

    @Test
    fun `a dismissed sheet does not come back with the app`() =
        runTest {
            startSession(snapshot = staleSyncing)
            at(80_000)
            assertEquals(listOf(TOR_SHEET), commands)

            repository.onPromptDismissed(isTorStarting = false)
            leave()
            at(180_000)
            comeBack()
            assertEquals(WalletConnectionStatus.Pending, status.value)
            at(600_000)
            assertEquals(serverUnreachable, status.value)
            assertEquals(listOf(TOR_SHEET), commands)
        }

    @Test
    fun `an open sheet stays open over a trip to the background until Tor works`() =
        runTest {
            startSession(snapshot = staleSyncing)
            at(80_000)
            onTop = TorFailureArgs::class
            leave()
            at(180_000)
            comeBack()
            at(185_000)
            assertEquals(listOf(TOR_SHEET), commands)

            probeResult = Result.WORKS
            snapshots.value = reachedSyncing
            at(214_999)
            assertEquals(listOf(TOR_SHEET), commands)
            at(215_000)
            assertEquals(listOf(TOR_SHEET, NavigationCommand.Back), commands)
        }

    /** As a mid-session cut looks after a return: the status climbs again, and the outage was kept. */
    @Test
    fun `a dismissed sheet of an outage does not come back with the app`() =
        runTest {
            startSession()
            at(10_000)
            ohttpUnavailable.value = true
            at(41_000)
            assertEquals(listOf(TOR_SHEET), commands)

            repository.onPromptDismissed(isTorStarting = false)
            leave()
            at(100_000)
            comeBack()
            snapshots.value = disconnected
            at(600_000)
            assertEquals(listOf(TOR_SHEET), commands)
        }

    @Test
    fun `an outage that outlasts the Tor failure opens the private connection sheet once the relay fails too`() =
        runTest {
            startSession()
            ohttpUnavailable.value = true
            at(30_000)
            assertEquals(listOf(TOR_SHEET), commands)

            onTop = TorFailureArgs::class
            probeResult = Result.WORKS
            at(119_999)
            assertEquals(listOf(TOR_SHEET), commands)
            at(120_000)
            assertEquals(listOf(TOR_SHEET, NavigationCommand.Back), commands)
            onTop = HomeArgs::class

            at(124_999)
            assertEquals(listOf(TOR_SHEET, NavigationCommand.Back), commands)
            at(125_000)
            assertEquals(listOf(TOR_SHEET, NavigationCommand.Back, OHTTP_SHEET), commands)
        }

    /** The private connection is checked on its own schedule, so its outage outlasts the Tor failure that caused it. */
    @Test
    fun `an outage that clears a few seconds after Tor recovers opens no private connection sheet`() =
        runTest {
            startSession()
            ohttpUnavailable.value = true
            at(30_000)
            onTop = TorFailureArgs::class
            probeResult = Result.WORKS
            isRelayDown = false
            at(120_000)
            onTop = HomeArgs::class

            at(124_000)
            ohttpUnavailable.value = false
            at(600_000)
            assertEquals(listOf(TOR_SHEET, NavigationCommand.Back), commands)
        }

    @Test
    fun `an outage that clears after the check of a Tor that works opens no private connection sheet`() =
        runTest {
            probeResult = Result.WORKS
            isRelayDown = false
            startSession()
            ohttpUnavailable.value = true
            at(34_000)
            ohttpUnavailable.value = false
            at(600_000)
            assertEquals(emptyList(), commands)
        }

    @Test
    fun `a dismissed sheet stays closed over a gap in the outage`() =
        runTest {
            startSession()
            ohttpUnavailable.value = true
            at(30_000)
            repository.onPromptDismissed(isTorStarting = false)
            at(40_000)
            ohttpUnavailable.value = false
            at(45_000)
            ohttpUnavailable.value = true
            at(600_000)
            assertEquals(listOf(TOR_SHEET), commands)
        }

    private fun TestScope.startSession(snapshot: WalletSnapshot = reachedSyncing) {
        torEnabled.value = true
        snapshots.value = snapshot
        backgroundScope.launch {
            walletConnectionStatusFlow(snapshots, network, torEnabled, foreground, testTimeSource)
                .collect { status.value = it }
        }
        repository.scope = backgroundScope
        repository.init()
        backgroundScope.launch { promptTorFailure() }
        backgroundScope.launch { promptOhttpUnavailable() }
        runCurrent()
    }

    private val getSendInProgress =
        GetSendInProgressUseCase(automaticServerRepository, MigrationSendRepositoryImpl())

    private suspend fun promptTorFailure() =
        PromptTorFailureUseCase(
            torFailureRepository = repository,
            getSendInProgress = getSendInProgress,
            applicationStateProvider = applicationState,
            appAccessLockProvider = mockk { every { isLocked } returns MutableStateFlow(false) },
            navigationRouter = navigationRouter,
        )()

    private suspend fun promptOhttpUnavailable() =
        ObserveOhttpUnavailablePromptUseCase(
            automaticServerRepository = automaticServerRepository,
            getSendInProgress = getSendInProgress,
            applicationStateProvider = applicationState,
            appAccessLockProvider = mockk { every { isLocked } returns MutableStateFlow(false) },
            navigationRouter = navigationRouter,
            requestHealthDetection = { true },
            torFailureRepository = repository,
            slowTorOfferRepository = mockk { every { isOffered } returns MutableStateFlow(false) },
        )()

    private companion object {
        val TOR_SHEET = NavigationCommand.Forward(listOf(TorFailureArgs))
        val OHTTP_SHEET = NavigationCommand.Forward(listOf(OhttpUnavailableArgs))
    }
}
