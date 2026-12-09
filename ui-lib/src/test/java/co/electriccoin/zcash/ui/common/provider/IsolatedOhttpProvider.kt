package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.lightwallet.client.OhttpHttpClient
import io.ktor.client.HttpClient

/**
 * An [HttpClientProvider] that runs every isolated OHTTP call on [client], calling [onIsolated] first. The shared
 * OHTTP client, the Ktor clients and the Tor client all fail: the swap APIs only use isolated OHTTP calls.
 */
internal fun isolatedOhttpProvider(client: OhttpHttpClient, onIsolated: () -> Unit = {}): HttpClientProvider =
    object : HttpClientProvider {
        override suspend fun isTorEnabled(): Boolean = false

        override suspend fun <T> withIsolatedOhttp(block: suspend (OhttpHttpClient) -> T): T {
            onIsolated()
            return block(client)
        }

        override suspend fun createOhttp(): OhttpHttpClient = error(ISOLATED_ONLY)

        override suspend fun createTor(): HttpClient = error(ISOLATED_ONLY)

        override suspend fun create(): HttpClient = error(ISOLATED_ONLY)
    }

private const val ISOLATED_ONLY = "The swap APIs must use withIsolatedOhttp() only"
