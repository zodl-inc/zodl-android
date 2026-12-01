package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.lightwallet.client.OhttpHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.serialization.kotlinx.json.json
import org.junit.Assume.assumeTrue

/** Hardcoded Zcash unified test address, broken across lines only to satisfy the line-length limit. */
internal const val UA_ADDRESS =
    "u18hpvuaw6thrqm7n7jnzcjp5jrwmpnnmfellk5tysm9xwayfywdn9jk3a29mh4hkk5ky" +
        "k24f23slg7xsftm9ckmsszhs7s6gjrcqdgrre3whzc2ak6572drqqzglf9qy6wsdhj73h" +
        "gu3gj3hy93f5q52083hgeka0q4tthr6l9usn78hx"

internal const val NEAR_RECIPIENT = "test.near"

/**
 * BTC payout for the Maya buildSwap test (the buy side): the genesis block address by default, which SwapKit
 * accepts; override it with the `ZCASH_LIVE_BTC_ADDRESS` env var. With `disableBuildTx` no funds ever move.
 */
internal val BTC_ADDRESS: String =
    System.getenv("ZCASH_LIVE_BTC_ADDRESS") ?: "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"

/**
 * ETH payout for the Maya deposit-structure test (the buy side, USDC on Ethereum): an EIP-55 checksummed test
 * address by default; override it with the `ZCASH_LIVE_ETH_ADDRESS` env var. With `disableBuildTx` no funds ever
 * move.
 */
internal val ETH_ADDRESS: String =
    System.getenv("ZCASH_LIVE_ETH_ADDRESS") ?: "0x52908400098527886E0F7030069857D2E4169EE7"

/**
 * Gate for the live swap-API integration tests ([KtorNearApiProviderLiveTest], [KtorSwapkitApiProviderLiveTest]).
 * They hit the real NEAR 1Click and SwapKit/Maya APIs through their OHTTP gateway aliases, so they are skipped unless
 * `ZCASH_RUN_LIVE_SWAP_API_TESTS=true` is set and must never run in CI. Both providers only speak OHTTP, which needs
 * the SDK's native codec, so on the JVM they fail at [realHttpClientProvider]'s OHTTP client until the harness can
 * build one. No credential lives in the source: the gateway injects the keys. Run them manually with, e.g.:
 *
 * ```
 * ZCASH_RUN_LIVE_SWAP_API_TESTS=true ./gradlew :ui-lib:testZcashmainnetStoreDebugUnitTest \
 *     --tests "co.electriccoin.zcash.ui.common.provider.KtorSwapkitApiProviderLiveTest"
 * ```
 */
internal fun assumeLiveApiTestsEnabled() = assumeTrue(System.getenv("ZCASH_RUN_LIVE_SWAP_API_TESTS") == "true")

/**
 * A real network-backed [HttpClientProvider] (clearnet, no Tor) for the live integration tests. Logs full
 * requests and responses, bodies included, so live runs show exactly what hits the wire, except the values of the
 * credential headers production sanitizes too ([SANITIZED_HEADERS]), so a run's output can be shared. It has no
 * OHTTP client: the JVM cannot load the SDK's native OHTTP codec.
 */
@Suppress("MagicNumber")
internal fun realHttpClientProvider(): HttpClientProvider =
    object : HttpClientProvider {
        override suspend fun create(): HttpClient =
            HttpClient(OkHttp) {
                install(ContentNegotiation) { json() }
                install(HttpTimeout) {
                    requestTimeoutMillis = 60_000
                    connectTimeoutMillis = 30_000
                    socketTimeoutMillis = 60_000
                }
                install(Logging) {
                    logger =
                        object : Logger {
                            override fun log(message: String) = println(message)
                        }
                    level = LogLevel.ALL
                    sanitizeHeader { header -> SANITIZED_HEADERS.any { it.equals(header, ignoreCase = true) } }
                }
                expectSuccess = true
            }

        override suspend fun createTor(): HttpClient = create()

        override suspend fun createOhttp(): OhttpHttpClient =
            error("The live API tests cannot build an OHTTP client: the SDK's OHTTP codec is native")

        override suspend fun isTorEnabled(): Boolean = false
    }
