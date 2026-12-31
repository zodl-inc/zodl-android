package co.electriccoin.zcash.ui.common.provider

import cash.z.ecc.android.sdk.exception.TorInitializationErrorException
import cash.z.ecc.android.sdk.internal.model.TorHttpTimeoutException
import cash.z.ecc.android.sdk.internal.model.TorHttpTransportException
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.design.util.getCausesAsSequence
import io.ktor.client.HttpClient
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.get
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Tells a Tor that can't connect from a server that doesn't answer, which the synchronizer reports the same way. Only
 * a real request can: the SDK creates its Tor client from cached data, without the network.
 */
interface TorConnectionProbe {
    suspend fun probe(): Result

    enum class Result {
        /** A server answered over Tor. */
        WORKS,

        /** Tor could not start, or no server could be reached over it. */
        FAILS,

        /** The probe says nothing about Tor, for example because the synchronizer was replaced meanwhile. */
        INCONCLUSIVE,
    }
}

class TorConnectionProbeImpl(
    private val httpClientProvider: HttpClientProvider,
    private val synchronizerProvider: SynchronizerProvider,
    private val lightWalletEndpointProvider: LightWalletEndpointProvider,
) : TorConnectionProbe {
    private val closingScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override suspend fun probe(): TorConnectionProbe.Result {
        val synchronizer = synchronizerProvider.getSynchronizer()
        val result = probeServers()
        return if (synchronizerProvider.synchronizer.value === synchronizer) {
            result
        } else {
            TorConnectionProbe.Result.INCONCLUSIVE
        }
    }

    /**
     * Asks two servers of different operators, so that one of them being down does not read as a Tor failure. Each gets
     * a client of its own: requests that share one Tor client wait for each other.
     *
     * The clients are created one by one, because the SDK starts Tor for one caller at a time and tries again for the
     * next one when that fails: a Tor that can't start is reported after the first attempt.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun probeServers(): TorConnectionProbe.Result {
        val endpoints = lightWalletEndpointProvider.getFallbackEndpoints()
        val hosts = setOf(endpoints.first().host, endpoints.last().host)
        val clients = mutableMapOf<String, HttpClient>()
        return try {
            hosts.forEach { clients[it] = httpClientProvider.createTor() }
            requestAll(clients)
        } catch (e: CancellationException) {
            throw e
        } catch (e: TorInitializationErrorException) {
            Twig.warn(e) { "Tor probe: no Tor client" }
            if (e.isSynchronizerClosed()) TorConnectionProbe.Result.INCONCLUSIVE else TorConnectionProbe.Result.FAILS
        } catch (e: Exception) {
            Twig.warn(e) { "Tor probe: no Tor client" }
            TorConnectionProbe.Result.INCONCLUSIVE
        } finally {
            close(clients.values)
        }
    }

    /** The first answer ends the probe. */
    private suspend fun requestAll(clients: Map<String, HttpClient>): TorConnectionProbe.Result {
        val results = mutableSetOf<TorConnectionProbe.Result>()
        return channelFlow { clients.forEach { (host, client) -> launch { send(request(host, client)) } } }
            .onEach { results += it }
            .firstOrNull { it == TorConnectionProbe.Result.WORKS }
            ?: results.singleOrNull()
            ?: TorConnectionProbe.Result.INCONCLUSIVE
    }

    /** The SDK refuses the Tor client of a synchronizer that is being closed with an [IllegalStateException]. */
    private fun TorInitializationErrorException.isSynchronizerClosed() =
        getCausesAsSequence().any { it is IllegalStateException }

    private suspend fun request(
        host: String,
        client: HttpClient
    ): TorConnectionProbe.Result {
        val withoutRedirects = client.config { followRedirects = false }
        return try {
            withoutRedirects.request(host)
        } finally {
            close(listOf(withoutRedirects))
        }
    }

    /** Any HTTP status proves that Tor works. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun HttpClient.request(host: String): TorConnectionProbe.Result =
        try {
            get("https://$host/")
            TorConnectionProbe.Result.WORKS
        } catch (e: CancellationException) {
            throw e
        } catch (_: ResponseException) {
            TorConnectionProbe.Result.WORKS
        } catch (e: TorHttpTransportException) {
            Twig.warn(e) { "Tor probe: transport failure" }
            TorConnectionProbe.Result.FAILS
        } catch (e: TorHttpTimeoutException) {
            Twig.warn(e) { "Tor probe: timeout" }
            TorConnectionProbe.Result.FAILS
        } catch (e: Exception) {
            Twig.warn(e) { "Tor probe: unexpected failure" }
            TorConnectionProbe.Result.INCONCLUSIVE
        }

    /**
     * Closing waits for a native request that is still running, up to its whole timeout, so it must not hold back a
     * cancelled probe.
     */
    private fun close(clients: Collection<HttpClient>) {
        closingScope.launch {
            clients.forEach { client ->
                runCatching { client.close() }
                    .onFailure { Twig.warn(it) { "Tor probe: closing the client failed" } }
            }
        }
    }
}
