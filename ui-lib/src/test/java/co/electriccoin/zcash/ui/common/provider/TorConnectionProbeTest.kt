package co.electriccoin.zcash.ui.common.provider

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.TorInitializationErrorException
import cash.z.ecc.android.sdk.exception.TorUnavailableException
import cash.z.ecc.android.sdk.internal.model.TorHttpTimeoutException
import cash.z.ecc.android.sdk.internal.model.TorHttpTransportException
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import co.electriccoin.zcash.ui.common.provider.TorConnectionProbe.Result
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** MOB-1934: only a real request tells whether Tor works. */
class TorConnectionProbeTest {
    private val synchronizer = MutableStateFlow<Synchronizer?>(mockk())
    private val httpClientProvider = mockk<HttpClientProvider>()
    private val requests = CopyOnWriteArrayList<String>()
    private var hosts = listOf(FIRST_HOST, "na.zec.rocks", LAST_HOST)

    private val probe =
        TorConnectionProbeImpl(
            httpClientProvider = httpClientProvider,
            synchronizerProvider =
                mockk {
                    every { this@mockk.synchronizer } returns this@TorConnectionProbeTest.synchronizer
                    coEvery { getSynchronizer() } answers { this@TorConnectionProbeTest.synchronizer.value!! }
                },
            lightWalletEndpointProvider =
                mockk {
                    every { getFallbackEndpoints() } answers
                        { hosts.map { LightWalletEndpoint(host = it, port = 443, isSecure = true) } }
                },
        )

    @Test
    fun anyStatusProvesThatTorWorks() =
        runTorTest {
            for (status in listOf(200, 301, 404, 415, 503)) {
                requests.clear()
                torAnswers {
                    respond(
                        content = "",
                        status = HttpStatusCode.fromValue(status),
                        headers = headersOf(HttpHeaders.Location, "https://elsewhere.example/")
                    )
                }

                assertEquals(Result.WORKS, probe.probe(), "status $status")
                val servers = setOf("https://$FIRST_HOST/", "https://$LAST_HOST/")
                assertTrue(servers.containsAll(requests), "status $status")
            }
        }

    @Test
    fun oneServerDownIsNotATorFailure() =
        runTorTest {
            torAnswers { request ->
                if (request.url.host == FIRST_HOST) throw TorHttpTransportException("down")
                respond("")
            }

            assertEquals(Result.WORKS, probe.probe())
            assertTrue("https://$LAST_HOST/" in requests)
        }

    @Test
    fun torFailsWhenNoServerIsReachedOverIt() =
        runTorTest {
            torAnswers { request ->
                if (request.url.host == FIRST_HOST) throw TorHttpTransportException("blocked")
                throw TorHttpTimeoutException("blocked")
            }

            assertEquals(Result.FAILS, probe.probe())
        }

    @Test
    fun aNetworkWithOneServerAsksItOnce() =
        runTorTest {
            hosts = listOf("testnet.zec.rocks")
            torAnswers { throw TorHttpTransportException("blocked") }

            assertEquals(Result.FAILS, probe.probe())
            assertEquals(listOf("https://testnet.zec.rocks/"), requests)
        }

    @Test
    fun anUnexpectedFailureSaysNothingAboutTor() =
        runTorTest {
            torAnswers { request ->
                if (request.url.host == FIRST_HOST) throw TorHttpTransportException("blocked")
                error("TorClient is disposed")
            }

            assertEquals(Result.INCONCLUSIVE, probe.probe())
        }

    @Test
    fun aTorThatCanNotStartFails() =
        runTorTest {
            coEvery { httpClientProvider.createTor() } throws
                TorInitializationErrorException(RuntimeException("bootstrap failed"))

            assertEquals(Result.FAILS, probe.probe())
            coVerify(exactly = 1) { httpClientProvider.createTor() }
        }

    @Test
    fun aSynchronizerBeingClosedIsNotATorFailure() =
        runTorTest {
            coEvery { httpClientProvider.createTor() } throws
                TorInitializationErrorException(IllegalStateException("LazyTorClient is disposed"))
            assertEquals(Result.INCONCLUSIVE, probe.probe())

            coEvery { httpClientProvider.createTor() } throws TorUnavailableException()
            assertEquals(Result.INCONCLUSIVE, probe.probe())
        }

    @Test
    fun aSynchronizerReplacedDuringTheProbeMakesItInconclusive() =
        runTorTest {
            torAnswers {
                synchronizer.value = mockk()
                throw TorHttpTransportException("closed")
            }

            assertEquals(Result.INCONCLUSIVE, probe.probe())
        }

    /** Neither request ends before both have arrived, each over a client of its own. */
    @Test
    fun bothServersAreAskedAtOnce() =
        runTorTest {
            val clients = mutableSetOf<HttpClient>()
            val arrived = CompletableDeferred<Unit>()
            coEvery { httpClientProvider.createTor() } answers
                {
                    client {
                        if (requests.size == 2) arrived.complete(Unit)
                        arrived.await()
                        throw TorHttpTransportException("blocked")
                    }.also { synchronized(clients) { clients += it } }
                }

            assertEquals(Result.FAILS, probe.probe())
            assertEquals(2, clients.size)
        }

    /** A native request that is running can't be cancelled, so the answer must not wait for it. */
    @Test
    fun theFirstAnswerDoesNotWaitForTheOtherServer() =
        runTorTest {
            val release = CompletableDeferred<Unit>()
            torAnswers { request ->
                if (request.url.host == FIRST_HOST) withContext(NonCancellable) { release.await() }
                respond("")
            }

            assertEquals(Result.WORKS, probe.probe())
            release.complete(Unit)
        }

    @Test
    fun theClientsAreClosedAfterTheProbeAndAfterItsCancellation() =
        runTorTest {
            val finished = torAnswers { respond("") }
            probe.probe()
            finished.forEach { it.coroutineContext.job.join() }

            requests.clear()
            val cancelled = torAnswers { awaitCancellation() }
            val job = launch { probe.probe() }
            while (requests.size < 2) yield()
            job.cancel()
            job.join()
            assertEquals(2, cancelled.size)
            cancelled.forEach { it.coroutineContext.job.join() }
        }

    /** Every client that is created answers with [answer]; returns those created so far. */
    private fun torAnswers(
        answer: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData
    ): List<HttpClient> {
        val clients = CopyOnWriteArrayList<HttpClient>()
        coEvery { httpClientProvider.createTor() } answers { client(answer).also { clients += it } }
        return clients
    }

    private fun client(answer: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        HttpClient(MockEngine) {
            expectSuccess = true
            engine {
                addHandler { request ->
                    requests += request.url.toString()
                    answer(request)
                }
            }
        }

    private fun runTorTest(block: suspend CoroutineScope.() -> Unit) =
        runBlocking { withTimeout(30.seconds, block) }

    private companion object {
        const val FIRST_HOST = "zec.rocks"
        const val LAST_HOST = "eu.zec.stardust.rest"
    }
}
