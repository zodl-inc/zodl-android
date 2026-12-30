package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.Synchronizer
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.privateconnection.RequestHealthDetection
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.NetworkConnectivityProvider
import co.electriccoin.zcash.ui.common.provider.NetworkState
import co.electriccoin.zcash.ui.common.provider.TorConnectionProbe
import co.electriccoin.zcash.ui.common.provider.TorConnectionProbe.Result
import co.electriccoin.zcash.ui.common.usecase.ObserveOhttpUnavailablePromptUseCase
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.ohttpunavailable.OhttpUnavailableArgs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** [SlowTorOfferRepositoryImpl] with the real Tor check and connection status, on virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class SlowTorOfferRepositoryTest : WalletConnectionStatusTestBase() {
    private val status = MutableStateFlow<WalletConnectionStatus>(WalletConnectionStatus.Pending)
    private val ohttpUnavailable = MutableStateFlow(false)
    private var ohttpSignal: Flow<Boolean> = ohttpUnavailable
    private val transactions = MutableStateFlow<List<Transaction>?>(null)
    private var probeResult = Result.WORKS
    private var probeTime = 3.seconds
    private var isReady = false
    private var isOffered = false
    private var torCheck = TorCheckState.IDLE
    private val seenTorChecks = mutableListOf<TorCheckState>()

    private val torProvider = mockk<IsTorEnabledStorageProvider> { every { observe() } returns torEnabled }
    private val networkProvider =
        mockk<NetworkConnectivityProvider> { every { observeNetworkState() } returns network }
    private val applicationState = mockk<ApplicationStateProvider> { every { isInForeground } returns foreground }
    private val automaticServerRepository =
        mockk<AutomaticServerRepository> {
            every { this@mockk.ohttpUnavailable } answers { ohttpSignal }
            coEvery { recheckOhttpOutage() } returns true
        }

    private val torFailureRepository =
        TorFailureRepositoryImpl(
            isTorEnabledStorageProvider = torProvider,
            networkConnectivityProvider = networkProvider,
            walletConnectionStatusRepository =
                mockk { every { this@mockk.status } returns this@SlowTorOfferRepositoryTest.status },
            automaticServerRepository = automaticServerRepository,
            applicationStateProvider = applicationState,
            torConnectionProbe =
                object : TorConnectionProbe {
                    override suspend fun probe(): Result {
                        delay(probeTime)
                        return probeResult
                    }
                },
        )

    private val repository =
        SlowTorOfferRepositoryImpl(
            walletSnapshotDataSource = mockk { every { observe() } returns snapshots },
            isTorEnabledStorageProvider = torProvider,
            networkConnectivityProvider = networkProvider,
            applicationStateProvider = applicationState,
            torFailureRepository = torFailureRepository,
            automaticServerRepository = automaticServerRepository,
            transactionRepository =
                mockk { every { this@mockk.transactions } returns this@SlowTorOfferRepositoryTest.transactions },
        )

    @Test
    fun `a slow Tor whose probe works is offered after a minute of connecting and stays`() =
        runTest {
            startSession(staleSyncing)
            at(59_999)
            assertFalse(isReady)
            at(60_000)
            assertTrue(isReady)

            assertTrue(repository.onPresented())
            at(75_000)
            assertTrue(isOffered)
            at(90_000)
            assertTrue(isOffered)
            assertEquals(TorCheckState.IDLE, torCheck)
            assertTrue(TorCheckState.CHECKING in seenTorChecks)
            assertFalse(TorCheckState.FAILING in seenTorChecks)
        }

    @Test
    fun `a Tor that fails ends the offer`() =
        runTest {
            probeResult = Result.FAILS
            startSession(staleSyncing)
            at(60_000)
            assertTrue(repository.onPresented())
            at(74_000)
            assertTrue(isOffered)

            at(80_000)
            assertEquals(TorCheckState.FAILING, torCheck)
            assertFalse(isOffered)
            assertFalse(repository.onAnswered())
        }

    @Test
    fun `a confirmed outage of the private connection holds a connecting offer back until it clears`() =
        runTest {
            startSession(initializing)
            at(20_000)
            ohttpUnavailable.value = true
            at(70_000)
            assertFalse(isReady)
            assertFalse(repository.onPresented())
            assertFalse(isOffered)

            ohttpUnavailable.value = false
            runCurrent()
            assertTrue(isReady)
        }

    /** The relay is asked over a Tor that is still starting, so it does not answer either. The probe starts at 15 s. */
    @Test
    fun `an outage that Tor may explain does not hold a connecting offer back`() =
        runTest {
            probeResult = Result.FAILS
            probeTime = 50.seconds
            startSession(initializing)
            at(44_000)
            ohttpUnavailable.value = true
            at(59_999)
            assertFalse(isReady)
            at(60_000)
            assertTrue(isReady)
            assertTrue(repository.onPresented())
            at(64_999)
            assertTrue(isOffered)

            at(65_000)
            assertEquals(TorCheckState.FAILING, torCheck)
            assertFalse(isOffered)
        }

    @Test
    fun `an open connecting offer outlasts an outage that is confirmed and its prompt waits`() =
        runTest {
            probeTime = 50.seconds
            startSession(initializing)
            val commands = startOutagePrompt()
            at(44_000)
            ohttpUnavailable.value = true
            at(60_000)
            assertTrue(repository.onPresented())
            at(69_999)
            assertFalse(torFailureRepository.isOhttpOutageConfirmed.first())
            at(70_000)
            assertTrue(torFailureRepository.isOhttpOutageConfirmed.first())
            assertTrue(isOffered)
            assertEquals(emptyList(), commands)

            repository.onAnswered()
            runCurrent()
            assertEquals(listOf<NavigationCommand>(NavigationCommand.Forward(listOf(OhttpUnavailableArgs))), commands)
        }

    @Test
    fun `an outage that is not confirmed yet holds an offer about a sync back`() =
        runTest {
            probeTime = 30.seconds
            startSession(reachedSyncing)
            at(44_000)
            ohttpUnavailable.value = true
            at(60_000)
            assertFalse(torFailureRepository.isOhttpOutageConfirmed.first())
            assertFalse(isReady)

            ohttpUnavailable.value = false
            at(76_000)
            assertTrue(isReady)
        }

    @Test
    fun `a sync that moves is never offered and one that stops is after a minute`() =
        runTest {
            startSession(syncing(0f))
            for (step in 1..10) {
                at(step * 30_000L)
                snapshots.value = syncing(step * 0.01f)
                runCurrent()
                assertFalse(isReady)
            }
            at(359_999)
            assertFalse(isReady)
            at(360_000)
            assertTrue(isReady)
        }

    @Test
    fun `a server that is lost during a sync pauses the count`() =
        runTest {
            startSession(reachedSyncing)
            at(30_000)
            snapshots.value = disconnected
            at(35_000)
            snapshots.value = reachedSyncing
            at(64_999)
            assertFalse(isReady)
            at(65_000)
            assertTrue(isReady)
        }

    @Test
    fun `a rebuild with the same list does not restart the count but a new list does`() =
        runTest {
            val first = transaction()
            transactions.value = listOf(first)
            startSession(staleSyncing)
            at(30_000)
            transactions.value = null
            runCurrent()
            transactions.value = listOf(first)
            at(40_000)
            transactions.value = listOf(first, transaction())
            at(99_999)
            assertFalse(isReady)
            at(100_000)
            assertTrue(isReady)
        }

    @Test
    fun `the same list after a rebuild leaves the count alone`() =
        runTest {
            val list = listOf(transaction())
            startSession(staleSyncing)
            at(10_000)
            transactions.value = list
            at(30_000)
            transactions.value = null
            runCurrent()
            transactions.value = list
            at(60_000)
            assertTrue(isReady)
        }

    @Test
    fun `transactions are followed only while Tor has work and nothing was answered`() =
        runTest {
            startSession(reachedSynced)
            assertEquals(0, transactions.subscriptionCount.value)

            snapshots.value = reachedSyncing
            at(60_000)
            assertEquals(1, transactions.subscriptionCount.value)
            repository.onPresented()
            runCurrent()
            assertEquals(1, transactions.subscriptionCount.value)

            assertTrue(repository.onAnswered())
            runCurrent()
            assertEquals(0, transactions.subscriptionCount.value)
        }

    @Test
    fun `transactions are followed only in the foreground and the first list after a return is no change`() =
        runTest {
            foreground.value = false
            startSession(reachedSyncing)
            at(10_000)
            assertEquals(0, transactions.subscriptionCount.value)

            comeBack()
            assertEquals(1, transactions.subscriptionCount.value)
            at(20_000)
            leave()
            assertEquals(0, transactions.subscriptionCount.value)

            at(30_000)
            comeBack()
            at(40_000)
            assertEquals(1, transactions.subscriptionCount.value)
            transactions.value = listOf(transaction())
            at(89_999)
            assertFalse(isReady)
            at(90_000)
            assertTrue(isReady)
        }

    @Test
    fun `an answer lasts over a rebuild and over Tor off and on until the app starts anew`() =
        runTest {
            answerOffer()
            snapshots.value = initializing
            at(200_000)
            assertFalse(isReady)
            torEnabled.value = false
            at(210_000)
            torEnabled.value = true
            at(400_000)
            assertFalse(isReady)

            repository.onAppStarted()
            at(459_999)
            assertFalse(isReady)
            at(460_000)
            assertTrue(isReady)
        }

    @Test
    fun `an answer is over with the wallet`() =
        runTest {
            answerOffer()
            snapshots.value = null
            runCurrent()
            snapshots.value = reachedSyncing
            runCurrent()
            at(119_999)
            assertFalse(isReady)
            at(120_000)
            assertTrue(isReady)
        }

    @Test
    fun `an offer is presented and answered only once`() =
        runTest {
            startSession(reachedSyncing)
            at(60_000)
            assertFalse(repository.onAnswered())
            assertTrue(repository.onPresented())
            assertFalse(repository.onPresented())
            assertTrue(repository.onAnswered())
            assertFalse(repository.onAnswered())
        }

    @Test
    fun `a closed offer comes back after another minute`() =
        runTest {
            startSession(reachedSyncing)
            at(60_000)
            repository.onPresented()
            repository.onClosed()
            at(119_999)
            assertFalse(isOffered)
            assertFalse(isReady)
            at(120_000)
            assertTrue(isReady)
        }

    @Test
    fun `an unconfirmed network and the background count nothing`() =
        runTest {
            startSession(reachedSyncing)
            at(50_000)
            network.value = NetworkState.UNCONFIRMED
            at(100_000)
            assertFalse(isReady)
            network.value = NetworkState.ONLINE
            at(150_000)
            leave()
            at(300_000)
            assertFalse(isReady)
            comeBack()
            at(359_999)
            assertFalse(isReady)
            at(360_000)
            assertTrue(isReady)
        }

    @Test
    fun `a private connection signal that fails does not stop the count`() =
        runTest {
            ohttpSignal = flow { error("broken") }
            startSession(reachedSyncing)
            at(60_000)
            assertTrue(isReady)
        }

    private fun TestScope.startOutagePrompt(): List<NavigationCommand> {
        val router = mockk<NavigationRouter>()
        val commands = router.recordCustomCommands { HomeArgs::class }
        val prompt =
            ObserveOhttpUnavailablePromptUseCase(
                automaticServerRepository = automaticServerRepository,
                getSendInProgress = mockk { every { observe() } returns flowOf(false) },
                applicationStateProvider = applicationState,
                appAccessLockProvider = mockk { every { isLocked } returns MutableStateFlow(false) },
                navigationRouter = router,
                requestHealthDetection = RequestHealthDetection { true },
                torFailureRepository = torFailureRepository,
                slowTorOfferRepository = repository,
            )
        backgroundScope.launch { prompt() }
        return commands
    }

    private fun TestScope.answerOffer() {
        startSession(reachedSyncing)
        at(60_000)
        assertTrue(repository.onPresented())
        assertTrue(repository.onAnswered())
        runCurrent()
        assertFalse(isOffered)
    }

    private fun TestScope.startSession(snapshot: WalletSnapshot) {
        torEnabled.value = true
        snapshots.value = snapshot
        backgroundScope.launch {
            walletConnectionStatusFlow(snapshots, network, torEnabled, foreground, testTimeSource)
                .collect { status.value = it }
        }
        torFailureRepository.scope = backgroundScope
        torFailureRepository.init()
        repository.scope = backgroundScope
        repository.timeSource = testTimeSource
        repository.init()
        backgroundScope.launch { repository.isReadyToShow.collect { isReady = it } }
        backgroundScope.launch { repository.isOffered.collect { isOffered = it } }
        backgroundScope.launch {
            torFailureRepository.state.collect {
                torCheck = it
                seenTorChecks += it
            }
        }
        runCurrent()
    }

    private fun syncing(progress: Float) =
        snapshot(Synchronizer.Status.SYNCING, isChainTipFresh = true, progress = progress)

    private fun transaction() = mockk<Transaction>()
}
