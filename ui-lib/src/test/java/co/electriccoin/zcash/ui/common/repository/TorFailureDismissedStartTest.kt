package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.ui.common.provider.NetworkState
import co.electriccoin.zcash.ui.common.provider.TorConnectionProbe
import co.electriccoin.zcash.ui.common.provider.TorConnectionProbe.Result
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** A sheet that is closed while Tor starts tells the failure of that start too, but not that of a later one. */
@OptIn(ExperimentalCoroutinesApi::class)
class TorFailureDismissedStartTest {
    private val torEnabled = MutableStateFlow<Boolean?>(true)
    private val network = MutableStateFlow(NetworkState.ONLINE)
    private val status = MutableStateFlow<WalletConnectionStatus>(WalletConnectionStatus.UpToDate)
    private val ohttpUnavailable = MutableStateFlow(false)
    private val foreground = MutableStateFlow(true)
    private var probeResult = Result.FAILS
    private var isFailing = false
    private var prompt: Int? = null

    private val repository =
        TorFailureRepositoryImpl(
            isTorEnabledStorageProvider = mockk { every { observe() } returns torEnabled },
            networkConnectivityProvider = mockk { every { observeNetworkState() } returns network },
            walletConnectionStatusRepository =
                mockk { every { this@mockk.status } returns this@TorFailureDismissedStartTest.status },
            automaticServerRepository =
                mockk {
                    every { this@mockk.ohttpUnavailable } returns this@TorFailureDismissedStartTest.ohttpUnavailable
                },
            applicationStateProvider = mockk { every { isInForeground } returns foreground },
            torConnectionProbe =
                object : TorConnectionProbe {
                    override suspend fun probe() = probeResult
                },
        )

    @Test
    fun aFailureOfADismissedStartIsNotToldButALaterOneIs() =
        runRepositoryTest {
            dismissStart()
            show(SERVER_UNREACHABLE)
            assertTrue(isFailing)
            assertNull(prompt)
            ohttpUnavailable.value = true
            runCurrent()
            assertNull(prompt, "an outage does not make it another start")
            ohttpUnavailable.value = false

            probeResult = Result.WORKS
            advanceTimeBy(61.seconds)
            assertFalse(isFailing)
            assertNull(prompt)

            show(WalletConnectionStatus.UpToDate)
            probeResult = Result.FAILS
            show(SERVER_UNREACHABLE)
            assertEquals(0, prompt)
        }

    @Test
    fun aDismissedStartEndsWithWhateverEndsThatStart() {
        val ends =
            listOf<suspend TestScope.() -> Unit>(
                { show(WalletConnectionStatus.SyncRunning) },
                {
                    network.value = NetworkState.NONE
                    runCurrent()
                    network.value = NetworkState.ONLINE
                },
                {
                    torEnabled.value = false
                    runCurrent()
                    torEnabled.value = true
                },
                {
                    foreground.value = false
                    runCurrent()
                    foreground.value = true
                },
                { repository.retry() },
                { repository.onAppStarted() },
                {
                    probeResult = Result.WORKS
                    advanceTimeBy(6.seconds)
                    probeResult = Result.FAILS
                    advanceTimeBy(5.seconds)
                },
            )
        runRepositoryTest {
            for ((index, end) in ends.withIndex()) {
                probeResult = Result.WORKS
                show(WalletConnectionStatus.UpToDate)
                assertFalse(isFailing)
                probeResult = Result.FAILS
                dismissStart()
                end()
                runCurrent()
                show(SERVER_UNREACHABLE)
                assertTrue(isFailing, "end $index")
                assertNotNull(prompt, "end $index")
            }
        }
    }

    @Test
    fun aHiddenFailureStaysHiddenUntilItEnds() =
        runRepositoryTest {
            dismissStart()
            show(SERVER_UNREACHABLE)
            assertTrue(isFailing)

            show(WalletConnectionStatus.SyncRunning)
            assertTrue(isFailing, "the probe still fails")
            assertNull(prompt, "a server is reached")
            foreground.value = false
            runCurrent()
            foreground.value = true
            runCurrent()
            assertTrue(isFailing)
            assertNull(prompt, "back from the background")
        }

    @Test
    fun aFailureAfterAHiddenOneIsTold() {
        val ends =
            listOf<() -> Unit>(
                { network.value = NetworkState.NONE },
                { torEnabled.value = false },
                { repository.retry() },
                { repository.onAppStarted() },
            )
        runRepositoryTest {
            for ((index, end) in ends.withIndex()) {
                probeResult = Result.WORKS
                show(WalletConnectionStatus.UpToDate)
                probeResult = Result.FAILS
                dismissStart()
                show(SERVER_UNREACHABLE)
                assertTrue(isFailing, "end $index")
                assertNull(prompt, "end $index")

                end()
                runCurrent()
                network.value = NetworkState.ONLINE
                torEnabled.value = true
                runCurrent()
                assertTrue(isFailing, "end $index")
                assertNotNull(prompt, "end $index")
            }
        }
    }

    /** Only a start is covered: a sync that was slow while Tor was being checked says nothing about its failure. */
    @Test
    fun aSheetClosedAboutASlowSyncDoesNotHideAFailure() =
        runRepositoryTest {
            show(WalletConnectionStatus.Reconnecting)
            repository.onPromptDismissed(isTorStarting = false)
            show(SERVER_UNREACHABLE)

            assertEquals(0, prompt)
        }

    private fun runRepositoryTest(block: suspend TestScope.() -> Unit) =
        runTest {
            repository.scope = backgroundScope
            repository.init()
            backgroundScope.launch { repository.state.collect { isFailing = it == TorCheckState.FAILING } }
            backgroundScope.launch { repository.prompt.collect { prompt = it } }
            runCurrent()
            block()
        }

    private fun TestScope.dismissStart() {
        show(WalletConnectionStatus.Connecting(isStillConnecting = true))
        repository.onPromptDismissed(isTorStarting = true)
        runCurrent()
    }

    private fun TestScope.show(next: WalletConnectionStatus) {
        status.value = next
        runCurrent()
    }

    private companion object {
        val SERVER_UNREACHABLE = WalletConnectionStatus.Problem(ConnectionProblem.SERVER_UNREACHABLE)
    }
}
