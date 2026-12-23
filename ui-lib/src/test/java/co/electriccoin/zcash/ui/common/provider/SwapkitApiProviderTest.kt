package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.lightwallet.client.OhttpHttpClient
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitQuoteRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackStatus
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackType
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [KtorSwapkitApiProvider] drives the SwapKit (Maya) HTTP API through the OHTTP gateway alias `swapkit.zodl.com`.
 * The contract these tests pin down:
 * - every call runs on an isolated OHTTP client ([HttpClientProvider.withIsolatedOhttp]), never on `create()` or
 *   `createTor()`, and is one of the five calls the gateway allows: `GET /tokens?provider=…`, and `POST /price`,
 *   `/v3/quote`, `/v3/swap` and `/track` as `application/json` without a query;
 * - the app sends no `x-api-key` and no `Authorization` header: the gateway injects the key;
 * - a URL the OHTTP client cannot route fails before anything is sent;
 * - the DTOs deserialize SwapKit's mixed shapes — amounts as JSON **strings** (`expectedBuyAmount`) and
 *   prices/slippage as bare JSON **numbers** (`price_usd`, `meta.assets[].price`, `meta.affiliateFee`) — and
 *   tolerate unknown keys;
 * - every non-2xx answer is an [OhttpSwapkitErrorException] with its status, carrying the SwapKit error body when it
 *   parsed, else none: an empty or unparsable body never fails differently.
 */
class SwapkitApiProviderTest {
    private val requests = mutableListOf<OhttpHttpClient.Request>()

    private var responseStatus = 200
    private var responseBody = "{}"
    private var canHandle = true

    private var isolatedOhttpCalls = 0

    private val ohttpClient =
        mockk<OhttpHttpClient> {
            every { canHandle(any()) } answers { canHandle }
            coEvery { execute(any()) } answers {
                requests += firstArg<OhttpHttpClient.Request>()
                OhttpHttpClient.Response(status = responseStatus, body = responseBody.toByteArray())
            }
        }

    private val provider = KtorSwapkitApiProvider(isolatedOhttpProvider(ohttpClient) { isolatedOhttpCalls++ })

    @Test
    fun getSupportedTokensIsAGetOfTokensWithTheProviderOnly() =
        runBlocking {
            responseBody = TOKENS_BODY

            val response = provider.getSupportedTokens("MAYACHAIN")

            val request = requests.single()
            assertEquals("GET", request.method)
            assertEquals("https://swapkit.zodl.com/tokens?provider=MAYACHAIN", request.url)
            assertTrue(request.body.isEmpty(), "a GET carries no body")
            assertTrue(request.headers.isEmpty(), "a GET carries no headers: ${request.headers}")
            assertNoCredentialHeader(request)
            assertUsesIsolatedOhttpOnce()

            assertEquals(2, response.tokens.size)
            val zec = response.tokens.single { it.identifier == "ZEC.ZEC" }
            assertEquals(8, zec.decimals)
            assertEquals("ZEC", zec.ticker)
            assertEquals("zcash", zec.chainId)
        }

    @Test
    fun getPricesParsesNumericPricesAndSendsLeanRequest() =
        runBlocking {
            responseBody = PRICE_BODY

            val response = provider.getPrices(listOf("ZEC.ZEC", "BTC.BTC"))

            val request = requests.single()
            assertJsonPost(request, "https://swapkit.zodl.com/price")
            val body = request.bodyText()
            assertEquals("""{"tokens":[{"identifier":"ZEC.ZEC"},{"identifier":"BTC.BTC"}],"metadata":false}""", body)

            assertEquals(BigDecimal("381.48"), response.single { it.identifier == "ZEC.ZEC" }.priceUsd)
            assertEquals(BigDecimal("59817"), response.single { it.identifier == "BTC.BTC" }.priceUsd)
            assertUsesIsolatedOhttpOnce()
        }

    @Test
    fun requestQuoteParsesMixedStringAndNumberRouteFields() =
        runBlocking {
            responseBody = QUOTE_BODY

            val response =
                provider.requestQuote(
                    SwapkitQuoteRequestDto(
                        sellAsset = "ZEC.ZEC",
                        buyAsset = "BTC.BTC",
                        sellAmount = "1.0",
                        slippage = 2.0,
                        providers = listOf("MAYACHAIN_STREAMING")
                    )
                )

            val request = requests.single()
            assertJsonPost(request, "https://swapkit.zodl.com/v3/quote")
            val body = request.bodyText()
            assertTrue(body.contains("\"sellAsset\":\"ZEC.ZEC\""), "request must echo sellAsset: $body")
            assertTrue(body.contains("MAYACHAIN_STREAMING"), "request must restrict to the Maya provider: $body")

            val route = response.routes.single()
            assertEquals("r1", route.routeId)
            assertEquals(listOf("MAYACHAIN_STREAMING"), route.providers)
            assertEquals(BigDecimal("99.01"), route.expectedBuyAmount)
            assertEquals(BigDecimal("97.03"), route.expectedBuyAmountMaxSlippage)
            assertEquals(BigDecimal("0.0006"), route.fees.single().amount)
            assertEquals(
                BigDecimal("35.1"),
                route.meta
                    ?.assets
                    ?.single()
                    ?.price
            )
            assertEquals(15.0, route.meta?.affiliateFee)
            assertUsesIsolatedOhttpOnce()
        }

    @Test
    fun buildSwapParsesTargetAddressAndMemo() =
        runBlocking {
            responseBody = SWAP_BODY

            val response =
                provider.buildSwap(
                    SwapkitSwapRequestDto(
                        routeId = "r1",
                        sourceAddress = "t1source",
                        destinationAddress = "bc1qdest"
                    )
                )

            val request = requests.single()
            assertJsonPost(request, "https://swapkit.zodl.com/v3/swap")
            val body = request.bodyText()
            assertTrue(body.contains("\"sourceAddress\":\"t1source\""), "must send sourceAddress: $body")
            assertTrue(body.contains("\"destinationAddress\":\"bc1qdest\""), "must send destinationAddress: $body")
            assertTrue(body.contains("\"disableBuildTx\":true"), "must disable tx build: $body")
            assertTrue(body.contains("\"disableBalanceCheck\":true"), "must disable balance check: $body")

            assertEquals("t1RBkNvault", response.targetAddress)
            assertEquals("=:b:bc1qdest:123/3/0:_/nc:15/0", response.memo)
            assertUsesIsolatedOhttpOnce()
        }

    @Test
    fun trackParsesStatusAndRealizedAmounts() =
        runBlocking {
            responseBody = TRACK_BODY

            val response = provider.track(SwapkitTrackRequestDto(hash = "deposittxid", chainId = "zcash"))

            val request = requests.single()
            assertJsonPost(request, "https://swapkit.zodl.com/track")
            assertEquals("""{"hash":"deposittxid","chainId":"zcash"}""", request.bodyText())

            assertEquals(SwapkitTrackStatus.COMPLETED, response.status)
            assertEquals("ZEC.ZEC", response.fromAsset)
            assertEquals(BigDecimal("0.1297"), response.fromAmount)
            assertEquals(BigDecimal("0.03064351"), response.toAmount)
            assertUsesIsolatedOhttpOnce()
        }

    /** The deposit-only answer SwapKit gives before Maya observed the deposit parses, legs and `-1` amounts too. */
    @Test
    fun trackParsesADepositOnlyAnswer() =
        runBlocking {
            responseBody = TRACK_DEPOSIT_ONLY_BODY

            val response = provider.track(SwapkitTrackRequestDto(hash = "9ff08d0a", chainId = "zcash"))

            assertEquals(SwapkitTrackType.NATIVE_SEND, response.type)
            assertEquals(SwapkitTrackStatus.COMPLETED, response.trackingStatus)
            assertEquals("ZEC.ZEC", response.toAsset)
            assertEquals(BigDecimal("-1"), response.toAmount)
            assertEquals("", response.toAddress)
            val leg = assertNotNull(response.legs).single()
            assertEquals(SwapkitTrackType.NATIVE_SEND, leg.type)
            assertEquals("ZEC.ZEC", leg.toAsset)
            assertEquals(BigDecimal("-1"), leg.fromAmount)
        }

    /**
     * The five calls are exactly the gateway's allowlist, each with its method, path and query: a `GET` of
     * `/tokens?provider=MAYACHAIN` and `POST`s of `/price`, `/v3/quote`, `/v3/swap` and `/track` without a query, and
     * none of them carries a credential.
     */
    @Test
    fun theFiveCallsAreExactlyTheGatewaysAllowlist() =
        runBlocking {
            responseBody = TOKENS_BODY
            provider.getSupportedTokens("MAYACHAIN")
            responseBody = PRICE_BODY
            provider.getPrices(listOf("ZEC.ZEC"))
            responseBody = QUOTE_BODY
            provider.requestQuote(quoteRequest())
            responseBody = SWAP_BODY
            provider.buildSwap(SwapkitSwapRequestDto(routeId = "r1", sourceAddress = "t1", destinationAddress = "bc1"))
            responseBody = TRACK_BODY
            provider.track(SwapkitTrackRequestDto(hash = "deposittxid", chainId = "zcash"))

            assertEquals(
                listOf(
                    "GET" to "https://swapkit.zodl.com/tokens?provider=MAYACHAIN",
                    "POST" to "https://swapkit.zodl.com/price",
                    "POST" to "https://swapkit.zodl.com/v3/quote",
                    "POST" to "https://swapkit.zodl.com/v3/swap",
                    "POST" to "https://swapkit.zodl.com/track",
                ),
                requests.map { it.method to it.url }
            )
            requests.forEach(::assertNoCredentialHeader)
        }

    /** An HTML page answered with `200`, as a captive portal or a misrouted gateway gives, fails to decode. */
    @Test
    fun anHtmlSuccessBodyFailsWithTheDecodingError() {
        runBlocking {
            responseBody = "<html><body>Welcome</body></html>"

            assertFailsWith<SerializationException> { provider.requestQuote(quoteRequest()) }
            assertFailsWith<SerializationException> {
                provider.track(SwapkitTrackRequestDto(hash = "deposittxid", chainId = "zcash"))
            }
        }
    }

    /** A cancelled call is cancelled, never turned into a SwapKit error. */
    @Test
    fun aCancellationPropagates() {
        runBlocking {
            coEvery { ohttpClient.execute(any()) } throws CancellationException("left the screen")

            assertFailsWith<CancellationException> { provider.requestQuote(quoteRequest()) }
            assertFailsWith<CancellationException> { provider.getSupportedTokens("MAYACHAIN") }
        }
    }

    /** Each call runs on an isolated OHTTP client of its own, as NEAR's do. */
    @Test
    fun everyCallRunsOnAnIsolatedOhttpClient() =
        runBlocking {
            responseBody = TOKENS_BODY
            provider.getSupportedTokens("MAYACHAIN")
            responseBody = PRICE_BODY
            provider.getPrices(listOf("ZEC.ZEC"))

            assertEquals(2, isolatedOhttpCalls)
        }

    /** Without an OHTTP route for the alias (a testnet client, an SDK without it) nothing is sent. */
    @Test
    fun aUrlTheOhttpClientCannotRouteFailsBeforeAnythingIsSent() {
        runBlocking {
            canHandle = false

            val exception = assertFailsWith<IllegalStateException> { provider.requestQuote(quoteRequest()) }

            assertTrue(exception.message.orEmpty().contains("swapkit.zodl.com/v3/quote"))
            assertTrue(requests.isEmpty(), "nothing may be sent without a route")
        }
    }

    @Test
    fun aSwapkitErrorBodyIsCarriedWithItsStatus() {
        runBlocking {
            responseStatus = 400
            responseBody = """{"error":"noRoutesFound","message":"No routes"}"""

            val exception = assertFailsWith<OhttpSwapkitErrorException> { provider.requestQuote(quoteRequest()) }

            assertEquals(400, exception.status)
            assertEquals("noRoutesFound", exception.error?.error)
            assertEquals("https://swapkit.zodl.com/v3/quote", exception.url)
        }
    }

    @Test
    fun aMessageOnlyErrorBodyIsCarried() {
        runBlocking {
            responseStatus = 400
            responseBody = """{"message":"sellAssetAmountTooSmall"}"""

            val exception = assertFailsWith<OhttpSwapkitErrorException> { provider.requestQuote(quoteRequest()) }

            assertEquals("sellAssetAmountTooSmall", exception.error?.message)
        }
    }

    /** An empty, unparsable or field-less body is an error without a SwapKit body, never a decoding failure. */
    @Test
    fun anErrorBodyThatIsNotASwapkitErrorCarriesNone() {
        runBlocking {
            responseStatus = 502
            listOf("", "plain text, not a SwapKit error", "<html>bad gateway</html>", "[]", "{}", "null").forEach {
                responseBody = it

                val exception = assertFailsWith<OhttpSwapkitErrorException> { provider.requestQuote(quoteRequest()) }

                assertEquals(502, exception.status)
                assertNull(exception.error, "body: $it")
            }
        }
    }

    /** The gateway's abuse fuse answers `429` with `retry-after` and no SwapKit body. */
    @Test
    fun theGateways429CarriesItsStatusWithoutABody() {
        runBlocking {
            responseStatus = 429
            responseBody = "Too Many Requests"

            val exception = assertFailsWith<OhttpSwapkitErrorException> { provider.getPrices(listOf("ZEC.ZEC")) }

            assertEquals(429, exception.status)
            assertNull(exception.error)
        }
    }

    /** A key or allowlist refusal keeps its status, and the SwapKit code when one came back. */
    @Test
    fun aGatewayRejectionCarriesItsStatus() {
        runBlocking {
            responseStatus = 401
            responseBody = """{"error":"apiKeyInvalid"}"""
            val unauthorized = assertFailsWith<OhttpSwapkitErrorException> { provider.requestQuote(quoteRequest()) }
            assertEquals(401, unauthorized.status)
            assertEquals("apiKeyInvalid", unauthorized.error?.error)

            responseStatus = 403
            responseBody = "forbidden"
            val forbidden = assertFailsWith<OhttpSwapkitErrorException> { provider.requestQuote(quoteRequest()) }
            assertEquals(403, forbidden.status)
            assertNull(forbidden.error)
        }
    }

    /** `/track`'s `404 txNotFound` keeps its code, which the data source reads as "not indexed yet". */
    @Test
    fun trackTxNotFoundIsCarried() {
        runBlocking {
            responseStatus = 404
            responseBody = """{"error":"txNotFound","message":"Transaction not found"}"""

            val exception =
                assertFailsWith<OhttpSwapkitErrorException> {
                    provider.track(SwapkitTrackRequestDto(hash = "0".repeat(64), chainId = "zcash"))
                }

            assertEquals(404, exception.status)
            assertEquals("txNotFound", exception.error?.error)
            assertEquals("https://swapkit.zodl.com/track", exception.url)
        }
    }

    /** The query of `/tokens` is kept out of the error. */
    @Test
    fun theQueryIsKeptOutOfTheError() {
        runBlocking {
            responseStatus = 500

            val exception = assertFailsWith<OhttpSwapkitErrorException> { provider.getSupportedTokens("MAYACHAIN") }

            assertEquals("https://swapkit.zodl.com/tokens", exception.url)
            assertFalse(exception.message.orEmpty().contains("MAYACHAIN"))
        }
    }

    /** A 2xx body that does not decode fails with the decoding error. */
    @Test
    fun aSuccessBodyThatDoesNotDecodeFails() {
        runBlocking {
            responseBody = "not json"

            assertFailsWith<SerializationException> { provider.requestQuote(quoteRequest()) }
        }
    }

    private fun quoteRequest() =
        SwapkitQuoteRequestDto(
            sellAsset = "ZEC.ZEC",
            buyAsset = "BTC.BTC",
            sellAmount = "1.0",
            providers = listOf("MAYACHAIN_STREAMING")
        )

    private fun assertJsonPost(request: OhttpHttpClient.Request, url: String) {
        assertEquals("POST", request.method)
        assertEquals(url, request.url)
        assertFalse(request.url.contains('?'), "a POST carries no query: ${request.url}")
        assertEquals(listOf("Content-Type" to "application/json"), request.headers)
        assertNoCredentialHeader(request)
    }

    /** The gateway injects the SwapKit key; the app sends neither it nor an `Authorization` header. */
    private fun assertNoCredentialHeader(request: OhttpHttpClient.Request) {
        assertFalse(
            request.headers.any { (name, _) ->
                name.equals("x-api-key", ignoreCase = true) || name.equals("Authorization", ignoreCase = true)
            },
            "no credential header may be sent: ${request.headers}"
        )
    }

    private fun OhttpHttpClient.Request.bodyText(): String = body.decodeToString()

    private fun assertUsesIsolatedOhttpOnce() {
        assertEquals(1, isolatedOhttpCalls, "every call runs on an isolated OHTTP client")
    }
}

/** Real-ish SwapKit response shapes, including unknown keys and the string/number mix the DTOs must tolerate. */
private val TOKENS_BODY =
    """
    {
      "provider": "MAYACHAIN",
      "name": "SwapKit MAYACHAIN token list",
      "version": { "major": 1, "minor": 0, "patch": 0 },
      "count": 2,
      "tokens": [
        {
          "chain": "ZEC", "chainId": "zcash", "ticker": "ZEC", "identifier": "ZEC.ZEC",
          "symbol": "ZEC", "name": "Zcash", "decimals": 8, "logoURI": "https://x/zec.png",
          "coingeckoId": "zcash", "futureUnknownField": true
        },
        {
          "chain": "BTC", "chainId": "bitcoin", "ticker": "BTC", "identifier": "BTC.BTC",
          "symbol": "BTC", "name": "Bitcoin", "decimals": 8
        }
      ]
    }
    """.trimIndent()

private val PRICE_BODY =
    """
    [
      { "identifier": "ZEC.ZEC", "provider": "", "price_usd": 381.48, "timestamp": 1782723138776 },
      { "identifier": "BTC.BTC", "provider": "", "price_usd": 59817, "timestamp": 1782723138681 }
    ]
    """.trimIndent()

private val QUOTE_BODY =
    """
    {
      "quoteId": "q1",
      "routes": [
        {
          "routeId": "r1",
          "providers": ["MAYACHAIN_STREAMING"],
          "sellAsset": "ZEC.ZEC",
          "buyAsset": "BTC.BTC",
          "sellAmount": "1.0",
          "expectedBuyAmount": "99.01",
          "expectedBuyAmountMaxSlippage": "97.03",
          "totalSlippageBps": -70.38,
          "fees": [
            { "type": "inbound", "amount": "0.0006", "asset": "ZEC.ZEC", "chain": "ZEC",
              "protocol": "MAYACHAIN_STREAMING" }
          ],
          "expiration": "1782723200",
          "meta": {
            "assets": [ { "asset": "ZEC.ZEC", "price": 35.1, "image": "https://x/zec.png" } ],
            "affiliateFee": 15,
            "tags": ["RECOMMENDED"]
          }
        }
      ]
    }
    """.trimIndent()

private val SWAP_BODY =
    """
    {
      "swapId": "s1",
      "targetAddress": "t1RBkNvault",
      "inboundAddress": "t1RBkNvault",
      "memo": "=:b:bc1qdest:123/3/0:_/nc:15/0",
      "meta": { "affiliateFee": 15 }
    }
    """.trimIndent()

private val TRACK_BODY =
    """
    {
      "chainId": "zcash", "hash": "dfa2039a", "block": 3394634,
      "type": "swap", "status": "completed", "trackingStatus": "completed",
      "fromAsset": "ZEC.ZEC", "fromAmount": "0.1297", "fromAddress": "t1from",
      "toAsset": "ETH.ETH", "toAmount": "0.03064351", "toAddress": "0xdest",
      "finalisedAt": -1
    }
    """.trimIndent()

private val TRACK_DEPOSIT_ONLY_BODY =
    """
    {
      "chainId": "zcash", "hash": "9ff08d0a", "block": 3518578,
      "type": "native_send", "status": "completed", "trackingStatus": "completed",
      "fromAsset": "ZEC.ZEC", "fromAmount": "-1", "fromAddress": "",
      "toAsset": "ZEC.ZEC", "toAmount": "-1", "toAddress": "",
      "finalisedAt": 1792062897, "meta": { "provider": "" }, "payload": { "memo": "" },
      "legs": [
        {
          "chainId": "zcash", "hash": "9ff08d0a", "block": 3518578, "type": "native_send",
          "status": "completed", "trackingStatus": "completed", "fromAsset": "ZEC.ZEC", "fromAmount": "-1",
          "fromAddress": "", "toAsset": "ZEC.ZEC", "toAmount": "-1", "toAddress": "", "finalisedAt": 1792062897
        }
      ]
    }
    """.trimIndent()
