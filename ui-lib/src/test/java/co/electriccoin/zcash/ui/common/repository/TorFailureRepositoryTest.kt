package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.TorInitializationErrorException
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import co.electriccoin.zcash.ui.common.provider.HttpClientProvider
import co.electriccoin.zcash.ui.common.provider.NetworkState
import co.electriccoin.zcash.ui.common.provider.TorConnectionProbe
import co.electriccoin.zcash.ui.common.provider.TorConnectionProbe.Result
import co.electriccoin.zcash.ui.common.provider.TorConnectionProbeImpl
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.Duration.Companion.seconds

/** MOB-1934: Tor is blamed only when a probe confirms it, for an online phone that can't reach its server. */
@OptIn(ExperimentalCoroutinesApi::class)
class TorFailureRepositoryTest {
    private val torEnabled = MutableStateFlow<Boolean?>(true)
    private val network = MutableStateFlow(NetworkState.ONLINE)
    private val status = MutableStateFlow<WalletConnectionStatus>(WalletConnectionStatus.UpToDate)
    private val ohttpUnavailable = MutableStateFlow(false)
    private val foreground = MutableStateFlow(true)
    private val probe = FakeProbe()

    /** What the relay checks answer, one after another; the last one stays. */
    private var relay = listOf<Boolean?>(true)
    private var relayChecks = 0
    private var relayCheckDuration = ZERO

    private val repository = repository()

    private var state = TorCheckState.IDLE
    private var prompt: Int? = null
    private var isOhttpOutageConfirmed = false
    private val isFailing get() = state == TorCheckState.FAILING

    @Test
    fun aBlockedTorIsReportedOnceTheServerIsUnreachable() =
        runRepositoryTest {
            show(WalletConnectionStatus.Connecting(isStillConnecting = false))
            assertEquals(0, probe.count)

            show(WalletConnectionStatus.Connecting(isStillConnecting = true))
            assertEquals(1, probe.count)
            assertFalse(isFailing)

            show(SERVER_UNREACHABLE)
            assertTrue(isFailing)
            assertEquals(1, probe.count)
        }

    @Test
    fun aWorkingTorIsNotBlamedForASilentServer() =
        runRepositoryTest {
            probe.result = Result.WORKS
            show(WalletConnectionStatus.Reconnecting)
            show(SERVER_UNREACHABLE)
            advanceTimeBy(60.seconds)

            assertEquals(TorCheckState.IDLE, state)
            assertEquals(2, probe.count, "one more probe after the server was blamed, and no further")
        }

    @Test
    fun anInconclusiveProbeIsRepeated() =
        runRepositoryTest {
            probe.result = Result.INCONCLUSIVE
            show(SERVER_UNREACHABLE)
            assertEquals(1, probe.count)

            probe.result = Result.FAILS
            advanceTimeBy(4.seconds)
            assertEquals(1, probe.count)
            advanceTimeBy(2.seconds)
            assertEquals(2, probe.count)
            assertTrue(isFailing)
        }

    @Test
    fun anOfflinePhoneNeverBlamesTor() =
        runRepositoryTest {
            network.value = NetworkState.NONE
            show(OFFLINE)
            show(SERVER_UNREACHABLE)
            network.value = NetworkState.UNCONFIRMED
            runCurrent()

            assertFalse(isFailing)
            assertEquals(0, probe.count)
        }

    @Test
    fun backOnlineTheFailureIsConfirmedAgain() =
        runRepositoryTest {
            show(SERVER_UNREACHABLE)
            assertTrue(isFailing)

            network.value = NetworkState.NONE
            show(OFFLINE)
            assertFalse(isFailing)

            network.value = NetworkState.ONLINE
            show(WalletConnectionStatus.Reconnecting)
            assertEquals(2, probe.count)
            assertFalse(isFailing)
            show(SERVER_UNREACHABLE)
            assertTrue(isFailing)
        }

    @Test
    fun backOnlineARecoveredTorIsNotBlamed() =
        runRepositoryTest {
            show(SERVER_UNREACHABLE)
            network.value = NetworkState.NONE
            show(OFFLINE)

            probe.result = Result.WORKS
            network.value = NetworkState.ONLINE
            show(WalletConnectionStatus.Reconnecting)
            show(SERVER_UNREACHABLE)

            assertFalse(isFailing)
        }

    @Test
    fun aRetryChecksAgainWithoutAStatusChange() =
        runRepositoryTest {
            show(SERVER_UNREACHABLE)
            val gate = CompletableDeferred<Unit>()
            probe.gate = gate

            repository.retry()
            runCurrent()
            assertEquals(TorCheckState.CHECKING, state)
            assertEquals(2, probe.count)

            gate.complete(Unit)
            runCurrent()
            assertTrue(isFailing)

            probe.result = Result.WORKS
            repository.retry()
            runCurrent()
            assertFalse(isFailing)
        }

    @Test
    fun withTorOffThereIsNothingToCheck() =
        runRepositoryTest {
            show(SERVER_UNREACHABLE)
            assertTrue(isFailing)

            torEnabled.value = false
            runCurrent()
            assertFalse(isFailing)

            torEnabled.value = null
            runCurrent()
            assertFalse(isFailing)
            assertEquals(1, probe.count)
        }

    @Test
    fun theBackgroundCancelsARunningProbe() =
        runRepositoryTest {
            probe.gate = CompletableDeferred()
            show(SERVER_UNREACHABLE)
            assertEquals(1, probe.running)

            foreground.value = false
            runCurrent()
            assertEquals(0, probe.running)
            assertFalse(isFailing)

            probe.gate = null
            foreground.value = true
            runCurrent()
            assertEquals(2, probe.count)
            assertTrue(isFailing)
        }

    @Test
    fun onlyTheLatestResultIsPublished() =
        runRepositoryTest {
            show(WalletConnectionStatus.Connecting(isStillConnecting = true))
            advanceTimeBy(1.seconds)
            assertEquals(1, probe.count)

            probe.result = Result.WORKS
            advanceTimeBy(5.seconds)
            assertEquals(2, probe.count)
            show(SERVER_UNREACHABLE)
            assertFalse(isFailing)
            advanceTimeBy(60.seconds)
            assertEquals(TorCheckState.IDLE, state)
        }

    @Test
    fun aTorThatFailsOnlyLaterIsStillBlamed() =
        runRepositoryTest {
            probe.result = Result.WORKS
            show(WalletConnectionStatus.Connecting(isStillConnecting = true))
            advanceTimeBy(1.seconds)

            probe.result = Result.FAILS
            show(SERVER_UNREACHABLE)
            advanceTimeBy(5.seconds)
            assertTrue(isFailing)
        }

    /** Tor was cut while the engine kept saying that it syncs. */
    @Test
    fun aPrivateConnectionOutageAloneIsAReasonToCheckTor() =
        runRepositoryTest {
            probe.duration = 30.seconds
            show(WalletConnectionStatus.SyncRunning)
            advanceTimeBy(60.seconds)
            assertEquals(0, probe.count)

            setOutage(true)
            assertEquals(TorCheckState.CHECKING, state)
            advanceTimeBy(29.seconds)
            assertEquals(TorCheckState.CHECKING, state)
            advanceTimeBy(2.seconds)
            assertTrue(isFailing)
            assertFalse(isOhttpOutageConfirmed)
        }

    @Test
    fun anOutageIsConfirmedOnceTorIsKnownToWork() =
        runRepositoryTest {
            probe.duration = 3.seconds
            probe.result = Result.WORKS
            setOutage(true)
            advanceTimeBy(2.seconds)
            assertFalse(isOhttpOutageConfirmed)

            advanceTimeBy(2.seconds)
            assertEquals(TorCheckState.IDLE, state)
            assertFalse(isOhttpOutageConfirmed)
            assertEquals(1, relayChecks)

            advanceTimeBy(5.seconds)
            assertTrue(isOhttpOutageConfirmed)
            advanceTimeBy(600.seconds)
            assertEquals(2, relayChecks)

            setOutage(false)
            assertFalse(isOhttpOutageConfirmed)
        }

    /** Tor worked when the slow server was checked, but that says nothing about an outage that begins later. */
    @Test
    fun aNewOutageIsCheckedAnew() =
        runRepositoryTest {
            probe.result = Result.WORKS
            show(SERVER_UNREACHABLE)
            assertEquals(TorCheckState.IDLE, state)

            probe.result = Result.FAILS
            setOutage(true)
            assertTrue(isFailing)
            assertFalse(isOhttpOutageConfirmed)
        }

    @Test
    fun anOutageWithoutTorIsConfirmedAtOnce() =
        runRepositoryTest {
            torEnabled.value = false
            runCurrent()
            setOutage(true)

            assertTrue(isOhttpOutageConfirmed)
            assertEquals(0, probe.count)
        }

    /** The outage was seen over the failing Tor; without Tor it must show itself again. */
    @Test
    fun turningTorOffDoesNotConfirmTheOutageItCaused() =
        runRepositoryTest {
            setOutage(true)
            assertTrue(isFailing)

            torEnabled.value = false
            runCurrent()
            assertEquals(TorCheckState.IDLE, state)
            assertFalse(isOhttpOutageConfirmed)

            setOutage(false)
            setOutage(true)
            assertTrue(isOhttpOutageConfirmed)
        }

    @Test
    fun aCheckWithoutAVerdictEndsAfterAWhile() =
        runRepositoryTest {
            probe.result = Result.INCONCLUSIVE
            setOutage(true)
            advanceTimeBy(159.seconds)
            assertEquals(TorCheckState.CHECKING, state)
            assertFalse(isOhttpOutageConfirmed)

            advanceTimeBy(2.seconds)
            assertEquals(TorCheckState.IDLE, state)
            assertTrue(isOhttpOutageConfirmed)
            val count = probe.count
            advanceTimeBy(200.seconds)
            assertEquals(count, probe.count)
        }

    @Test
    fun aProbeThatNeverReturnsEndsAfterAWhileToo() =
        runRepositoryTest {
            probe.gate = CompletableDeferred()
            setOutage(true)
            advanceTimeBy(161.seconds)

            assertTrue(isOhttpOutageConfirmed)
            assertEquals(0, probe.running)
        }

    /** On a fresh install: the SDK starts Tor for one caller at a time, and never remembers that it failed. */
    @Test
    fun aTorThatCanNotStartIsBlamedEvenBehindAnotherCaller() =
        runTest {
            val starting = Mutex()
            val httpClientProvider =
                mockk<HttpClientProvider> {
                    coEvery { createTor() } coAnswers
                        {
                            starting.withLock {
                                delay(60.seconds)
                                throw TorInitializationErrorException(RuntimeException("bootstrap failed"))
                            }
                        }
                }
            val synchronizer = MutableStateFlow<Synchronizer?>(mockk())
            val realProbe =
                TorConnectionProbeImpl(
                    httpClientProvider = httpClientProvider,
                    synchronizerProvider =
                        mockk {
                            every { this@mockk.synchronizer } returns synchronizer
                            coEvery { getSynchronizer() } answers { synchronizer.value!! }
                        },
                    lightWalletEndpointProvider =
                        mockk {
                            every { getFallbackEndpoints() } returns
                                listOf("zec.rocks", "eu.zec.stardust.rest")
                                    .map { LightWalletEndpoint(host = it, port = 443, isSecure = true) }
                        },
                )
            val repository = repository(realProbe)
            val states = mutableListOf<TorCheckState>()
            backgroundScope.launch { runCatching { httpClientProvider.createTor() } }
            runCurrent()
            status.value = SERVER_UNREACHABLE
            repository.scope = backgroundScope
            repository.init()
            runCurrent()
            backgroundScope.launch { repository.state.collect { states += it } }

            advanceTimeBy(119.seconds)
            assertEquals(listOf(TorCheckState.CHECKING), states)
            advanceTimeBy(2.seconds)
            assertEquals(listOf(TorCheckState.CHECKING, TorCheckState.FAILING), states)

            advanceTimeBy(600.seconds)
            assertEquals(listOf(TorCheckState.CHECKING, TorCheckState.FAILING), states)
        }

    @Test
    fun aConfirmedFailureIsProbedEveryMinuteUntilTorWorks() =
        runRepositoryTest {
            show(SERVER_UNREACHABLE)
            assertTrue(isFailing)
            advanceTimeBy(59.seconds)
            assertEquals(1, probe.count)
            advanceTimeBy(2.seconds)
            assertEquals(2, probe.count)

            probe.result = Result.INCONCLUSIVE
            advanceTimeBy(60.seconds)
            assertEquals(3, probe.count)
            assertTrue(isFailing)

            probe.result = Result.WORKS
            advanceTimeBy(60.seconds)
            assertEquals(4, probe.count)
            assertEquals(TorCheckState.IDLE, state)
            advanceTimeBy(600.seconds)
            assertEquals(4, probe.count)
        }

    @Test
    fun aRecheckThatNeverReturnsDoesNotStopTheNextOne() =
        runRepositoryTest {
            show(SERVER_UNREACHABLE)
            probe.gate = CompletableDeferred()
            advanceTimeBy(61.seconds)
            assertEquals(2, probe.count)

            probe.gate = null
            probe.result = Result.WORKS
            advanceTimeBy(221.seconds)
            assertEquals(TorCheckState.IDLE, state)
        }

    @Test
    fun aConfirmedFailureIsProbedOnlyInTheForegroundAndAtOnceOnReturn() =
        runRepositoryTest {
            show(SERVER_UNREACHABLE)
            foreground.value = false
            advanceTimeBy(600.seconds)
            assertEquals(1, probe.count)
            assertTrue(isFailing)

            foreground.value = true
            runCurrent()
            assertEquals(2, probe.count)
            assertTrue(isFailing)
        }

    @Test
    fun aReachedServerOnlyStartsAProbe() =
        runRepositoryTest {
            show(SERVER_UNREACHABLE)
            show(WalletConnectionStatus.SyncRunning)
            assertEquals(2, probe.count)
            assertTrue(isFailing)

            show(WalletConnectionStatus.Reconnecting)
            probe.result = Result.WORKS
            assertTrue(isFailing)
            show(WalletConnectionStatus.UpToDate)
            assertEquals(3, probe.count)
            assertEquals(TorCheckState.IDLE, state)
        }

    @Test
    fun aGapInTheOutageKeepsTheFailureAndItsDismissal() =
        runRepositoryTest {
            show(WalletConnectionStatus.SyncRunning)
            setOutage(true)
            assertEquals(0, prompt)
            repository.onPromptDismissed(isTorStarting = false)
            runCurrent()
            assertNull(prompt)

            setOutage(false)
            assertEquals(2, probe.count, "a server is reached and there is no outage")
            assertTrue(isFailing)
            setOutage(true)
            assertTrue(isFailing)
            assertNull(prompt)
            assertFalse(isOhttpOutageConfirmed)
        }

    @Test
    fun anOutageThatOutlastsTheTorFailureIsConfirmed() =
        runRepositoryTest {
            setOutage(true)
            assertTrue(isFailing)

            probe.result = Result.WORKS
            advanceTimeBy(61.seconds)
            assertEquals(TorCheckState.IDLE, state)
            assertFalse(isOhttpOutageConfirmed)
            advanceTimeBy(5.seconds)
            assertTrue(isOhttpOutageConfirmed)
        }

    @Test
    fun aRelayThatAnswersInBetweenIsNotDown() =
        runRepositoryTest {
            relay = listOf(true, false, true, null, true, false)
            probe.result = Result.WORKS
            setOutage(true)
            advanceTimeBy(600.seconds)

            assertTrue(relayChecks > 6)
            assertFalse(isOhttpOutageConfirmed)
        }

    @Test
    fun aRelayThatFailsLaterIsStillReported() =
        runRepositoryTest {
            relay = listOf(false, true)
            probe.result = Result.WORKS
            setOutage(true)
            advanceTimeBy(59.seconds)
            assertEquals(1, relayChecks)

            advanceTimeBy(7.seconds)
            assertEquals(3, relayChecks)
            assertTrue(isOhttpOutageConfirmed)
        }

    @Test
    fun anOutageThatClearsEndsTheRelayCheck() =
        runRepositoryTest {
            relay = listOf(false)
            probe.result = Result.WORKS
            setOutage(true)
            setOutage(false)
            advanceTimeBy(600.seconds)

            assertEquals(1, relayChecks)
            assertFalse(isOhttpOutageConfirmed)
        }

    /** A failure from before the background counts for nothing, and neither does the check that was running. */
    @Test
    fun theBackgroundSuspendsTheRelayCheckWhichThenStartsOver() =
        runRepositoryTest {
            relayCheckDuration = 2.seconds
            probe.result = Result.WORKS
            setOutage(true)
            advanceTimeBy(8.seconds)
            assertEquals(2, relayChecks)

            foreground.value = false
            advanceTimeBy(600.seconds)
            assertEquals(2, relayChecks)
            assertFalse(isOhttpOutageConfirmed)

            foreground.value = true
            advanceTimeBy(8.seconds)
            assertEquals(4, relayChecks)
            assertFalse(isOhttpOutageConfirmed)
            advanceTimeBy(2.seconds)
            assertTrue(isOhttpOutageConfirmed)
            assertEquals(1, probe.count, "Tor itself is not checked again")
        }

    @Test
    fun afterBeingOfflineBothTorAndTheRelayAreCheckedAgain() =
        runRepositoryTest {
            probe.result = Result.WORKS
            setOutage(true)
            assertEquals(1, relayChecks)

            network.value = NetworkState.UNCONFIRMED
            advanceTimeBy(600.seconds)
            assertEquals(1, relayChecks)
            assertFalse(isOhttpOutageConfirmed)

            network.value = NetworkState.ONLINE
            runCurrent()
            assertEquals(2, probe.count)
            assertEquals(2, relayChecks)
            assertFalse(isOhttpOutageConfirmed)
            advanceTimeBy(6.seconds)
            assertTrue(isOhttpOutageConfirmed)
        }

    @Test
    fun turningTorOffStartsTheRelayCheckOver() =
        runRepositoryTest {
            probe.result = Result.WORKS
            setOutage(true)
            advanceTimeBy(4.seconds)
            torEnabled.value = false
            runCurrent()
            assertEquals(2, relayChecks)
            assertFalse(isOhttpOutageConfirmed)

            advanceTimeBy(6.seconds)
            assertEquals(3, relayChecks)
            assertTrue(isOhttpOutageConfirmed)
        }

    @Test
    fun aNewUiPromptsAgainWhileTorStillFails() =
        runRepositoryTest {
            show(SERVER_UNREACHABLE)
            assertEquals(0, prompt)

            repository.onAppStarted()
            runCurrent()
            assertEquals(1, prompt)

            repository.onPromptDismissed(isTorStarting = false)
            runCurrent()
            assertNull(prompt)
            repository.onAppStarted()
            runCurrent()
            assertEquals(2, prompt)

            torEnabled.value = false
            runCurrent()
            assertNull(prompt)
            repository.onAppStarted()
            runCurrent()
            assertNull(prompt)
        }

    @Test
    fun aDismissalEndsWithItsFailure() =
        runRepositoryTest {
            show(SERVER_UNREACHABLE)
            repository.onPromptDismissed(isTorStarting = false)
            repository.retry()
            runCurrent()

            assertTrue(isFailing)
            assertEquals(0, prompt)
        }

    @Test
    fun aFailingOutageSignalDoesNotStopTheCheck() =
        runTest {
            val repository = repository(outage = flow { error("no signal") })
            repository.scope = backgroundScope
            repository.init()
            show(SERVER_UNREACHABLE)

            assertEquals(TorCheckState.FAILING, repository.state.first())
        }

    private fun repository(
        torConnectionProbe: TorConnectionProbe = probe,
        outage: Flow<Boolean> = ohttpUnavailable
    ) = TorFailureRepositoryImpl(
        isTorEnabledStorageProvider = mockk { every { observe() } returns torEnabled },
        networkConnectivityProvider = mockk { every { observeNetworkState() } returns network },
        walletConnectionStatusRepository =
            mockk { every { this@mockk.status } returns this@TorFailureRepositoryTest.status },
        automaticServerRepository =
            mockk {
                every { ohttpUnavailable } returns outage
                coEvery { recheckOhttpOutage() } coAnswers
                    {
                        val answer = relay[relayChecks.coerceAtMost(relay.lastIndex)]
                        relayChecks++
                        delay(relayCheckDuration)
                        answer
                    }
            },
        applicationStateProvider = mockk { every { isInForeground } returns foreground },
        torConnectionProbe = torConnectionProbe,
    )

    private fun runRepositoryTest(block: suspend TestScope.() -> Unit) =
        runTest {
            repository.scope = backgroundScope
            repository.init()
            backgroundScope.launch { repository.state.collect { state = it } }
            backgroundScope.launch { repository.prompt.collect { prompt = it } }
            backgroundScope.launch { repository.isOhttpOutageConfirmed.collect { isOhttpOutageConfirmed = it } }
            runCurrent()
            block()
        }

    private fun TestScope.show(next: WalletConnectionStatus) {
        status.value = next
        runCurrent()
    }

    private fun TestScope.setOutage(isUnavailable: Boolean) {
        ohttpUnavailable.value = isUnavailable
        runCurrent()
    }

    private class FakeProbe : TorConnectionProbe {
        var result = Result.FAILS
        var gate: CompletableDeferred<Unit>? = null
        var duration = ZERO
        var count = 0
        var running = 0

        override suspend fun probe(): Result {
            count++
            running++
            try {
                delay(duration)
                gate?.await()
            } finally {
                running--
            }
            return result
        }
    }

    private companion object {
        val SERVER_UNREACHABLE = WalletConnectionStatus.Problem(ConnectionProblem.SERVER_UNREACHABLE)
        val OFFLINE = WalletConnectionStatus.Problem(ConnectionProblem.OFFLINE)
    }
}
