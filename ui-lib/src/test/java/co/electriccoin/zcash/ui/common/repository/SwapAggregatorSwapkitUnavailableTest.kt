package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.lightwallet.client.OhttpHttpClient
import co.electriccoin.zcash.ui.common.datasource.SwapRateLimitedException
import co.electriccoin.zcash.ui.common.datasource.SwapkitProviderConfig
import co.electriccoin.zcash.ui.common.datasource.SwapkitSwapDataSource
import co.electriccoin.zcash.ui.common.model.CompositeSwapAsset
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.swapProvider
import co.electriccoin.zcash.ui.common.provider.BlockchainProvider
import co.electriccoin.zcash.ui.common.provider.HttpClientProvider
import co.electriccoin.zcash.ui.common.provider.KtorSwapkitApiProvider
import co.electriccoin.zcash.ui.common.provider.OhttpSwapkitErrorException
import co.electriccoin.zcash.ui.common.provider.SwapAssetCacheProvider
import io.ktor.client.HttpClient
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.withTimeout
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * SwapKit failing on its own never takes NEAR down: the real SwapKit source (repository, data source and OHTTP
 * provider) runs next to a NEAR double in the aggregator, with an OHTTP client that cannot route the
 * `swapkit.zodl.com` alias (a gateway without it, an SDK without it) or that the gateway answers with an error.
 * NEAR's assets are listed without SwapKit's error, nothing keeps loading, and NEAR's quote is offered alone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapAggregatorSwapkitUnavailableTest {
    private val testScope = CoroutineScope(UnconfinedTestDispatcher())

    /** The SwapKit paths the OHTTP client routes; every other one is refused by `canHandle`. */
    private var routablePaths = emptySet<String>()

    /** The status of `/tokens` when it is routed. */
    private var tokensStatus = HTTP_OK

    /** The status of every routed SwapKit call except `/tokens` and `/price`, which answers without a body. */
    private var quoteStatus = HTTP_OK

    private val swapkitDataSource =
        SwapkitSwapDataSource(
            configs = SwapkitProviderConfig.ALL,
            swapkitApiProvider = KtorSwapkitApiProvider(GatewayHttpClientProvider()),
            tokenIconProvider = mockk(relaxed = true),
            tokenNameProvider = mockk(relaxed = true),
            blockchainProvider =
                mockk<BlockchainProvider> {
                    every { getBlockchain(any()) } answers {
                        SwapAssetTestFixture.blockchain(firstArg<String>().lowercase())
                    }
                },
            addressResolver = mockk(relaxed = true),
        )

    private val swapkit =
        SwapkitSwapRepositoryImpl(
            swapDataSource = swapkitDataSource,
            swapAssetCacheProviders = SwapkitProviderConfig.ALL.associate { it.provider to emptyCache() },
            scope = testScope
        )

    private val near =
        FakeSwapRepository(listOf(SwapProvider.NEAR)).apply {
            assets.value = SwapAssetTestFixture.assetsData(data = listOf(NEAR_BTC), zecAsset = NEAR_ZEC)
        }

    private val aggregator = SwapAggregatorRepositoryImpl(sources = listOf(near, swapkit), scope = testScope)

    @AfterTest
    fun tearDown() {
        testScope.cancel()
    }

    /** Without a route for the alias, SwapKit's catalog fails and NEAR's assets are listed alone, without an error. */
    @Test
    fun anUnroutableSwapkitNeverHoldsNearsAssetsBack() =
        runBlocking {
            aggregator.requestRefreshAssetsOnce()

            val swapkitAssets = withTimeout(TIMEOUT_SECONDS.seconds) { swapkit.assets.first { !it.isLoading } }
            assertIs<IllegalStateException>(swapkitAssets.error)
            val merged = withTimeout(TIMEOUT_SECONDS.seconds) { aggregator.assets.first { !it.isLoading } }
            assertNull(merged.error)
            assertEquals(listOf<SwapAsset>(CompositeSwapAsset(listOf(NEAR_BTC))), merged.data)
        }

    /** A gateway answer without a SwapKit body on the catalog leaves NEAR's assets as they are, too. */
    @Test
    fun aRejectedSwapkitCatalogNeverHoldsNearsAssetsBack() =
        runBlocking {
            routablePaths = setOf("/tokens", "/price")
            quoteStatus = HTTP_FORBIDDEN
            tokensStatus = HTTP_FORBIDDEN

            aggregator.requestRefreshAssetsOnce()

            val swapkitAssets = withTimeout(TIMEOUT_SECONDS.seconds) { swapkit.assets.first { !it.isLoading } }
            assertEquals(HTTP_FORBIDDEN, assertIs<OhttpSwapkitErrorException>(swapkitAssets.error).status)
            val merged = withTimeout(TIMEOUT_SECONDS.seconds) { aggregator.assets.first { !it.isLoading } }
            assertNull(merged.error)
            assertEquals(listOf<SwapAsset>(CompositeSwapAsset(listOf(NEAR_BTC))), merged.data)
        }

    /** A SwapKit quote that cannot be routed settles as SwapKit's error, and NEAR's quote is the one offered. */
    @Test
    fun anUnroutableSwapkitQuoteLeavesNearsQuoteOffered() =
        runBlocking {
            routablePaths = setOf("/tokens", "/price")

            assertNearQuoteOfferedNextToASwapkitError<IllegalStateException>()
        }

    /** The gateway's own `429` and a key problem settle as SwapKit's error as well; NEAR's quote is offered. */
    @Test
    fun aGatewayErrorOnTheSwapkitQuoteLeavesNearsQuoteOffered() =
        runBlocking {
            routablePaths = setOf("/tokens", "/price", "/v3/quote")
            quoteStatus = HTTP_TOO_MANY_REQUESTS
            assertNearQuoteOfferedNextToASwapkitError<SwapRateLimitedException>()

            listOf(HTTP_UNAUTHORIZED, HTTP_FORBIDDEN).forEach { status ->
                quoteStatus = status
                assertNearQuoteOfferedNextToASwapkitError<OhttpSwapkitErrorException>()
            }
        }

    private suspend inline fun <reified T : Exception> assertNearQuoteOfferedNextToASwapkitError() {
        aggregator.requestRefreshAssetsOnce()
        val mayaBtc =
            assertNotNull(
                withTimeout(TIMEOUT_SECONDS.seconds) { swapkit.assets.first { !it.isLoading } }
                    .data
                    ?.flatMap { (it as? CompositeSwapAsset)?.assets ?: listOf(it) }
                    ?.firstOrNull { it.swapProvider == SwapProvider.MAYA && it.tokenTicker == "BTC" }
            )

        aggregator.requestExactInputQuote(
            amount = BigDecimal.ONE,
            address = "bc1qdestination",
            refundAddress = { "u1refund" },
            destinationAsset = CompositeSwapAsset(listOf(NEAR_BTC, mayaBtc)),
            slippage = BigDecimal("2")
        )
        val swapkitResult = withTimeout(TIMEOUT_SECONDS.seconds) { swapkit.quote.first { it != SwapQuoteData.Loading } }
        assertIs<T>(assertIs<SwapQuoteData.Error>(swapkitResult).exception)
        val nearQuote = SwapQuoteData.Success(nearQuote())
        near.quoteFlow.value = nearQuote

        val offered = withTimeout(TIMEOUT_SECONDS.seconds) { aggregator.quote.first { it != SwapQuoteData.Loading } }
        assertEquals(nearQuote, offered)
        assertTrue(
            aggregator.quotes
                .first()
                .orEmpty()
                .contains(nearQuote)
        )
    }

    private fun nearQuote() =
        FakeSwapQuote(
            originAsset = NEAR_ZEC,
            destinationAsset = NEAR_BTC,
            mode = SwapMode.EXACT_INPUT,
            amountIn = BigDecimal.ONE,
            amountInFormatted = BigDecimal.ONE,
            amountOutFormatted = BigDecimal("5"),
            depositAddress = "deposit",
            destinationAddress = "bc1qdestination",
            refundAddress = "u1refund",
            provider = SwapProvider.NEAR
        )

    private fun emptyCache(): SwapAssetCacheProvider =
        mockk(relaxed = true) { coEvery { get() } returns emptyList() }

    /** Answers the SwapKit calls the way the gateway would, for the paths in [routablePaths]. */
    private inner class GatewayHttpClientProvider : HttpClientProvider {
        override suspend fun isTorEnabled(): Boolean = false

        override suspend fun <T> withIsolatedOhttp(block: suspend (OhttpHttpClient) -> T): T =
            block(
                mockk<OhttpHttpClient> {
                    every { canHandle(any()) } answers { firstArg<String>().swapkitPath() in routablePaths }
                    coEvery { execute(any()) } answers {
                        when (firstArg<OhttpHttpClient.Request>().url.swapkitPath()) {
                            "/tokens" -> OhttpHttpClient.Response(tokensStatus, TOKENS_BODY.toByteArray())
                            "/price" -> OhttpHttpClient.Response(HTTP_OK, PRICE_BODY.toByteArray())
                            else -> OhttpHttpClient.Response(quoteStatus, ByteArray(0))
                        }
                    }
                }
            )

        override suspend fun createOhttp(): OhttpHttpClient = error("SwapKit uses withIsolatedOhttp() only")

        override suspend fun createTor(): HttpClient = error("SwapKit never uses createTor()")

        override suspend fun create(): HttpClient = error("SwapKit never uses create()")
    }

    private fun String.swapkitPath(): String = substringAfter("swapkit.zodl.com").substringBefore('?')
}

private val NEAR_BTC: SwapAsset = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")

private val NEAR_ZEC: SwapAsset = SwapAssetTestFixture.zecAsset()

private const val TIMEOUT_SECONDS = 5

private const val HTTP_OK = 200

private const val HTTP_UNAUTHORIZED = 401

private const val HTTP_FORBIDDEN = 403

private const val HTTP_TOO_MANY_REQUESTS = 429

private val TOKENS_BODY =
    """
    {
      "tokens": [
        { "chain": "ZEC", "chainId": "zcash", "ticker": "ZEC", "identifier": "ZEC.ZEC", "decimals": 8 },
        { "chain": "BTC", "chainId": "bitcoin", "ticker": "BTC", "identifier": "BTC.BTC", "decimals": 8 }
      ]
    }
    """.trimIndent()

private val PRICE_BODY =
    """
    [
      { "identifier": "ZEC.ZEC", "price_usd": 30 },
      { "identifier": "BTC.BTC", "price_usd": 100000 }
    ]
    """.trimIndent()
