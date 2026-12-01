package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.lightwallet.client.health.OhttpHealthCenter
import co.electriccoin.lightwallet.client.health.currentOhttpOperation
import co.electriccoin.lightwallet.client.health.runOhttpOperation
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchType
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitErrorDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitFeeDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitMetaAssetDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitMetaDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitQuoteResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitRouteDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitShieldedMemoDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapQuote
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTokenDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTokensResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackStatus
import co.electriccoin.zcash.ui.common.provider.BlockchainProvider
import co.electriccoin.zcash.ui.common.provider.OhttpSwapkitErrorException
import co.electriccoin.zcash.ui.common.provider.SwapkitApiProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.provider.TokenIconProvider
import co.electriccoin.zcash.ui.common.provider.TokenNameProvider
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.time.Clock
import kotlin.time.toKotlinInstant

/**
 * [SwapkitSwapDataSource] turns a SwapKit Maya quote into a two-output deposit, the value to Maya's transparent vault
 * and a zero-valued memo note to Maya's unified address, and fails closed on anything it cannot verify (the deposit
 * targets themselves are covered by [SwapkitSwapDataSourceDepositTest]). Several routed providers are quoted by one
 * `/v3/quote`, one result per provider that answered with a route.
 */
@Suppress("LargeClass")
class SwapkitSwapDataSourceTest {
    private val swapkitApiProvider = mockk<SwapkitApiProvider>()
    private val walletSynchronizer =
        mockk<Synchronizer> {
            coEvery { validateAddress(any()) } returns AddressType.Unified
            coEvery { validateAddress(MAYA_VAULT) } returns AddressType.Transparent
        }
    private val synchronizerProvider =
        mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns walletSynchronizer }
    private var now: kotlin.time.Instant = Instant.ofEpochSecond(1_700_000_000).toKotlinInstant()
    private val dataSource = dataSource(listOf(SwapkitProviderConfig.MAYA))

    private val zec = mayaAsset(tokenTicker = "zec", assetId = "ZEC.ZEC")
    private val btc = mayaAsset(tokenTicker = "btc", assetId = "BTC.BTC")

    /**
     * Every itemised fee is priced in USD except the inbound one, the ZEC network fee of the deposit the wallet
     * already pays as the proposal fee; the affiliate share is reported apart and never charged on input.
     */
    @Test
    fun feesArePricedFromTheItemisedFeesWithoutTheInboundFee() =
        runBlocking<Unit> {
            givenQuote()

            val quote = assertIs<SwapkitSwapQuote>(requestQuote())

            assertEquals(0, BigDecimal("1.1").compareTo(quote.providerFeesUsd))
            assertEquals(0, BigDecimal("0.1").compareTo(quote.affiliateFeeUsd))
            assertEquals(0, BigDecimal("1.1").compareTo(quote.getTotalFeesUsd(null)))
            assertEquals(0, BigDecimal("0.1").compareTo(quote.getTotal(null)))
        }

    /** A fee is priced from the quote's `meta.assets`; one in an asset nobody priced is left out. */
    @Test
    fun aFeeIsPricedFromTheQuoteMetaAndAnUnpricedOneIsLeftOut() =
        runBlocking<Unit> {
            val fees =
                listOf(
                    SwapkitFeeDto(type = "liquidity", amount = BigDecimal("2"), asset = "THOR.RUNE"),
                    SwapkitFeeDto(type = "outbound", amount = BigDecimal("5"), asset = "ARB.UNPRICED"),
                )
            val priced =
                route().copy(
                    fees = fees,
                    meta =
                        SwapkitMetaDto(
                            assets =
                                listOf(
                                    SwapkitMetaAssetDto(asset = "ZEC.ZEC", price = BigDecimal("30")),
                                    SwapkitMetaAssetDto(asset = "BTC.BTC", price = BigDecimal("100000")),
                                    SwapkitMetaAssetDto(asset = "THOR.RUNE", price = BigDecimal("1.5")),
                                )
                        )
                )
            givenQuote(routes = listOf(priced))

            val quote = assertIs<SwapkitSwapQuote>(requestQuote())

            assertEquals(0, BigDecimal("3").compareTo(quote.providerFeesUsd))
        }

    /** A memo refunding elsewhere is a rejected quote that names Maya, so the mismatch sheet can report it. */
    @Test
    fun aMemoRefundingAnotherAddressIsRejectedForMaya() =
        runBlocking<Unit> {
            givenQuote(swap = swapResponse(memo = "=:b:$DESTINATION/u1attacker:714956/3/0:_/nc:15/0"))

            val rejection = assertFailsWith<SwapQuoteMismatchException> { requestQuote() }

            assertEquals(SwapQuoteMismatchType.REFUND_ADDRESS, rejection.type)
            assertEquals("maya", rejection.provider)
            assertEquals("swap-id", rejection.depositAddress)
        }

    /** Only a `MAYACHAIN_STREAMING` route is used; there is no fallback to any other route. */
    @Test
    fun aQuoteWithoutAMayaRouteFindsNoRoute() =
        runBlocking<Unit> {
            givenQuote(routes = listOf(route(providers = listOf("CHAINFLIP"))))
            assertFailsWith<SwapRouteNotFoundException> { requestQuote() }
        }

    @Test
    fun swapkitErrorCodesMapToTypedExceptions() =
        runBlocking<Unit> {
            coEvery { swapkitApiProvider.requestQuote(any()) } throws swapkitError("sellAssetAmountTooSmall")
            assertFailsWith<QuoteLowAmountException> { requestQuote() }

            coEvery { swapkitApiProvider.requestQuote(any()) } throws swapkitError("noRoutesFound")
            assertFailsWith<SwapRouteNotFoundException> { requestQuote() }

            coEvery { swapkitApiProvider.requestQuote(any()) } throws swapkitError("invalidSourceAddress")
            val rejected = assertFailsWith<SwapAddressRejectedException> { requestQuote() }
            assertEquals("invalidSourceAddress", rejected.code)

            coEvery { swapkitApiProvider.requestQuote(any()) } throws swapkitError("swapSizeExceeded")
            assertFailsWith<SwapSizeExceededException> { requestQuote() }

            coEvery { swapkitApiProvider.requestQuote(any()) } throws swapkitError("rateLimitExceeded", status = 429)
            assertFailsWith<SwapRateLimitedException> { requestQuote() }
        }

    /** The gateway's abuse fuse answers `429` without a SwapKit body: rate-limited, like `rateLimitExceeded`. */
    @Test
    fun theGatewaysOwn429IsRateLimited() =
        runBlocking<Unit> {
            coEvery { swapkitApiProvider.requestQuote(any()) } throws gatewayError(429)

            assertFailsWith<SwapRateLimitedException> { requestQuote() }
        }

    /** A `/v3/swap` answered by the gateway's `429` is rate-limited too, for the provider it was asked for. */
    @Test
    fun theGateways429OnSwapIsRateLimited() =
        runBlocking<Unit> {
            givenQuote()
            coEvery { swapkitApiProvider.buildSwap(any()) } throws gatewayError(429)

            assertFailsWith<SwapRateLimitedException> { requestQuote() }
        }

    /**
     * A `401`, a `403` or `apiKeyInvalid` is a gateway or key problem: it is rethrown as it is, so the quote screen
     * shows its generic copy, never mapped to an error the user could act on.
     */
    @Test
    fun aGatewayRejectionIsRethrownAsItIs() =
        runBlocking<Unit> {
            listOf(gatewayError(401), gatewayError(403), swapkitError("apiKeyInvalid", status = 401)).forEach { error ->
                coEvery { swapkitApiProvider.requestQuote(any()) } throws error
                val thrown = assertFailsWith<OhttpSwapkitErrorException> { requestQuote() }
                assertEquals(error, thrown)
            }
        }

    /** An error answer whose body did not parse is rethrown as it is: SwapKit is unavailable for this request. */
    @Test
    fun anErrorWithoutASwapkitBodyIsRethrownAsItIs() =
        runBlocking<Unit> {
            val error = gatewayError(502)
            coEvery { swapkitApiProvider.requestQuote(any()) } throws error

            assertEquals(error, assertFailsWith<OhttpSwapkitErrorException> { requestQuote() })
        }

    /** A quote is an explicit user request, so its SwapKit calls run inside an OHTTP health operation. */
    @Test
    fun theQuoteRequestIsAttributedToAnOhttpHealthOperation() =
        runBlocking<Unit> {
            var quoteOperationId: String? = null
            var swapOperationId: String? = null
            givenQuote()
            coEvery { swapkitApiProvider.requestQuote(any()) } coAnswers {
                quoteOperationId = currentOhttpOperation()?.id
                SwapkitQuoteResponseDto(routes = listOf(route()))
            }
            coEvery { swapkitApiProvider.buildSwap(any()) } coAnswers {
                swapOperationId = currentOhttpOperation()?.id
                swapResponse()
            }

            requestQuote()

            assertNotNull(quoteOperationId)
            assertEquals(quoteOperationId, swapOperationId)
        }

    /**
     * The quote's health operation fails when no provider's quote can be offered, also when `/v3/quote` answered and
     * only `/v3/swap` failed, and succeeds when one provider's quote can be.
     */
    @Test
    fun theQuoteHealthOperationFailsOnlyWhenNoProviderGotAQuote() =
        runBlocking<Unit> {
            givenQuote()
            assertEquals(false, quoteOperationFailure { requestQuote() })

            coEvery { swapkitApiProvider.buildSwap(any()) } throws gatewayError(504)
            assertEquals(true, quoteOperationFailure { assertFailsWith<OhttpSwapkitErrorException> { requestQuote() } })
        }

    /**
     * Whether the health operation [request] ran judged its result as failed, by the `isFailure` it passed; null when
     * no operation returned a result. The operation's block runs without the health context here.
     */
    private suspend fun quoteOperationFailure(request: suspend () -> Unit): Boolean? {
        var failed: Boolean? = null
        mockkStatic(HEALTH_CONTEXT_FILE)
        try {
            coEvery {
                any<OhttpHealthCenter>().runOhttpOperation<Map<SwapProvider, Result<SwapQuote>>>(any(), any())
            } coAnswers {
                val isFailure = arg<(Map<SwapProvider, Result<SwapQuote>>) -> Boolean>(1)
                val result = arg<suspend () -> Map<SwapProvider, Result<SwapQuote>>>(2).invoke()
                failed = isFailure(result)
                result
            }
            request()
        } finally {
            unmockkStatic(HEALTH_CONTEXT_FILE)
        }
        return failed
    }

    /** A route list carrying only an error code maps it the same way as an error response. */
    @Test
    fun aQuoteErrorCodeWithoutRoutesMapsToATypedException() =
        runBlocking<Unit> {
            coEvery { swapkitApiProvider.requestQuote(any()) } returns
                SwapkitQuoteResponseDto(error = "swapSizeExceeded")
            assertFailsWith<SwapSizeExceededException> { requestQuote() }
        }

    /**
     * The memo names the buy token by its bare `CHAIN.TICKER`, as live Maya memos do. A quote requested before the
     * catalog loaded loads `/tokens` itself to check it, once.
     */
    @Test
    fun aBareTokenMemoIsCheckedAgainstACatalogLoadedOnDemand() =
        runBlocking<Unit> {
            val usdc = mayaAsset(tokenTicker = "usdc", assetId = ETH_USDC)
            val memo = "=:ETH.USDC:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"
            givenQuote(
                routes = listOf(route().copy(buyAsset = ETH_USDC)),
                swap = swapResponse(memo = memo),
                catalog = listOf("ZEC.ZEC", ETH_USDC)
            )

            assertEquals(memo, requestQuote(destinationAsset = usdc).depositMemo)
            assertEquals(memo, requestQuote(destinationAsset = usdc).depositMemo)

            coVerify(exactly = 1) { swapkitApiProvider.getSupportedTokens("MAYACHAIN") }
        }

    /** Quotes requested at once, before the catalog loaded, load `/tokens` once between them. */
    @Test
    fun concurrentBareTokenQuotesLoadTheCatalogOnce() =
        runBlocking<Unit> {
            val usdc = mayaAsset(tokenTicker = "usdc", assetId = ETH_USDC)
            val memo = "=:ETH.USDC:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"
            val swap = swapResponse(memo = memo)
            givenQuote(routes = listOf(route().copy(buyAsset = ETH_USDC)), swap = swap)
            val swapsBuilt = AtomicInteger()
            val bothSwapsBuilt = CompletableDeferred<Unit>()
            coEvery { swapkitApiProvider.buildSwap(any()) } coAnswers {
                if (swapsBuilt.incrementAndGet() == 2) bothSwapsBuilt.complete(Unit)
                swap
            }
            val catalogLoads = CompletableDeferred<Unit>()
            coEvery { swapkitApiProvider.getSupportedTokens("MAYACHAIN") } coAnswers {
                catalogLoads.await()
                tokens(listOf("ZEC.ZEC", ETH_USDC))
            }

            val quotes = List(2) { async(Dispatchers.Default) { requestQuote(destinationAsset = usdc) } }
            bothSwapsBuilt.await()
            delay(BOTH_QUOTES_REACH_THE_CATALOG_MS)
            catalogLoads.complete(Unit)

            quotes.awaitAll().forEach { assertEquals(memo, it.depositMemo) }
            coVerify(exactly = 1) { swapkitApiProvider.getSupportedTokens("MAYACHAIN") }
        }

    /** A memo naming its token by the full identifier or a short code is checked without `/tokens`. */
    @Test
    fun aFullIdentifierOrShortCodeMemoNeverLoadsTheCatalog() =
        runBlocking<Unit> {
            val usdc = mayaAsset(tokenTicker = "usdc", assetId = ETH_USDC)
            givenQuote(
                routes = listOf(route().copy(buyAsset = ETH_USDC)),
                swap = swapResponse(memo = "=:$ETH_USDC:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"),
            )
            requestQuote(destinationAsset = usdc)

            givenQuote()
            assertEquals(MEMO, requestQuote().depositMemo)

            coVerify(exactly = 0) { swapkitApiProvider.getSupportedTokens(any()) }
        }

    /** Two tokens of one chain and ticker make a bare `CHAIN.TICKER` memo ambiguous, which is a mismatch. */
    @Test
    fun aBareTokenMemoNamingSeveralCatalogAssetsIsAMismatch() =
        runBlocking<Unit> {
            val usdc = mayaAsset(tokenTicker = "usdc", assetId = ETH_USDC)
            val memo = "=:ETH.USDC:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"
            givenQuote(
                routes = listOf(route().copy(buyAsset = ETH_USDC)),
                swap = swapResponse(memo = memo),
                catalog = listOf("ZEC.ZEC", ETH_USDC, "ETH.USDC-0XOTHER")
            )

            assertFailsWith<SwapQuoteMismatchException> { requestQuote(destinationAsset = usdc) }
        }

    /**
     * Without a catalog the memo cannot be verified, so the quote is unusable: never a mismatch, which would be
     * reported as one and win over another provider's real error.
     */
    @Test
    fun anEmptyCatalogMakesTheQuoteUnusableNotAMismatch() =
        runBlocking<Unit> {
            val usdc = mayaAsset(tokenTicker = "usdc", assetId = ETH_USDC)
            val memo = "=:ETH.USDC:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"
            givenQuote(
                routes = listOf(route().copy(buyAsset = ETH_USDC)),
                swap = swapResponse(memo = memo),
                catalog = emptyList()
            )

            assertFailsWith<SwapQuoteUnusableException> { requestQuote(destinationAsset = usdc) }
        }

    @Test
    fun mayaNeverQuotesASwapIntoZec() =
        runBlocking<Unit> {
            assertFailsWith<IllegalArgumentException> {
                dataSource.requestQuotes(
                    amount = BigDecimal("0.1"),
                    refundAddress = "bc1qrefund",
                    destinationAddress = REFUND,
                    pairs = mapOf(SwapProvider.MAYA to SwapkitQuotePair(originAsset = btc, destinationAsset = zec)),
                    slippage = BigDecimal("2"),
                )
            }
            coVerify(exactly = 0) { swapkitApiProvider.requestQuote(any()) }
        }

    /**
     * One `/v3/quote` names the quote providers of every provider asked, and each route returned becomes the quote
     * of the provider its `providers` name, built with its own `/v3/swap`.
     */
    @Test
    fun oneQuoteRequestYieldsAQuotePerProviderThatAnswered() =
        runBlocking<Unit> {
            val twoProviders = dataSource(listOf(SwapkitProviderConfig.MAYA, SECOND_PROVIDER))
            givenQuote(
                routes =
                    listOf(
                        route(providers = listOf("MAYACHAIN_STREAMING")),
                        route(providers = listOf("SECOND"))
                            .copy(routeId = "second-route", expectedBuyAmount = BigDecimal("0.0074")),
                    )
            )

            val quotes = twoProviders.requestQuotes(pairs = bothProviders())

            assertEquals(setOf(SwapProvider.MAYA, SECOND_PROVIDER.provider), quotes.keys)
            assertEquals(SwapProvider.MAYA, quotes.getValue(SwapProvider.MAYA).getOrThrow().provider)
            val second = quotes.getValue(SECOND_PROVIDER.provider).getOrThrow()
            assertEquals(SECOND_PROVIDER.provider, second.provider)
            assertEquals(BigDecimal("0.0074"), second.amountOutFormatted)
            coVerify(exactly = 1) {
                swapkitApiProvider.requestQuote(match { it.providers == listOf("MAYACHAIN_STREAMING", "SECOND") })
            }
            coVerify(exactly = 1) { swapkitApiProvider.buildSwap(match { it.routeId == "route-id" }) }
            coVerify(exactly = 1) { swapkitApiProvider.buildSwap(match { it.routeId == "second-route" }) }
        }

    /** A provider SwapKit returned no route for is absent from the result; it is no error. */
    @Test
    fun aProviderWithoutARouteHasNoQuote() =
        runBlocking<Unit> {
            val twoProviders = dataSource(listOf(SwapkitProviderConfig.MAYA, SECOND_PROVIDER))
            givenQuote(routes = listOf(route(providers = listOf("MAYACHAIN_STREAMING"))))

            val quotes = twoProviders.requestQuotes(pairs = bothProviders())

            assertEquals(setOf(SwapProvider.MAYA), quotes.keys)
            coVerify(exactly = 1) { swapkitApiProvider.buildSwap(any()) }
        }

    /** One provider's unusable quote is that provider's failure and never drops another provider's quote. */
    @Test
    fun anUnusableQuoteFailsOnlyItsProvider() =
        runBlocking<Unit> {
            val twoProviders = dataSource(listOf(SwapkitProviderConfig.MAYA, SECOND_PROVIDER))
            givenQuote(
                routes =
                    listOf(
                        route(providers = listOf("MAYACHAIN_STREAMING")),
                        route(providers = listOf("SECOND")).copy(routeId = "second-route"),
                    )
            )
            coEvery { swapkitApiProvider.buildSwap(match { it.routeId == "second-route" }) } returns
                swapResponse(shieldedMemo = null)

            val quotes = twoProviders.requestQuotes(pairs = bothProviders())

            assertIs<SwapkitSwapQuote>(quotes.getValue(SwapProvider.MAYA).getOrThrow())
            assertIs<SwapQuoteUnusableException>(quotes.getValue(SECOND_PROVIDER.provider).exceptionOrNull())
        }

    /**
     * A route naming several configured providers belongs to none of them, so it is never built twice; each
     * provider is quoted only with a route naming it alone.
     */
    @Test
    fun aRouteNamingSeveralProvidersIsNeverClaimed() =
        runBlocking<Unit> {
            val twoProviders = dataSource(listOf(SwapkitProviderConfig.MAYA, SECOND_PROVIDER))
            givenQuote(
                routes =
                    listOf(
                        route(providers = listOf("MAYACHAIN_STREAMING", "SECOND")),
                        route(providers = listOf("SECOND")).copy(routeId = "second-route"),
                    )
            )

            val quotes = twoProviders.requestQuotes(pairs = bothProviders())

            assertEquals(setOf(SECOND_PROVIDER.provider), quotes.keys)
            coVerify(exactly = 0) { swapkitApiProvider.buildSwap(match { it.routeId == "route-id" }) }
            coVerify(exactly = 1) { swapkitApiProvider.buildSwap(match { it.routeId == "second-route" }) }
        }

    /** Only a shared route came back, so no provider has a route of its own and the request fails. */
    @Test
    fun onlyASharedRouteFailsTheRequest() =
        runBlocking<Unit> {
            val twoProviders = dataSource(listOf(SwapkitProviderConfig.MAYA, SECOND_PROVIDER))
            givenQuote(routes = listOf(route(providers = listOf("MAYACHAIN_STREAMING", "SECOND"))))

            assertFailsWith<SwapRouteNotFoundException> { twoProviders.requestQuotes(pairs = bothProviders()) }
            coVerify(exactly = 0) { swapkitApiProvider.buildSwap(any()) }
        }

    /**
     * Providers asked about different identifiers of a token (different contracts) get one `/v3/quote` each, naming
     * only their own quote providers, and the results are merged.
     */
    @Test
    fun providersAskedAboutDifferentPairsGetAQuoteRequestEach() =
        runBlocking<Unit> {
            val twoProviders = dataSource(listOf(SwapkitProviderConfig.MAYA, SECOND_PROVIDER))
            givenTwoPairQuotes()

            val quotes = twoProviders.requestQuotes(pairs = differentPairs())

            assertEquals(MEMO, quotes.getValue(SwapProvider.MAYA).getOrThrow().depositMemo)
            assertEquals(USDC_MEMO, quotes.getValue(SECOND_PROVIDER.provider).getOrThrow().depositMemo)
            coVerify(exactly = 2) { swapkitApiProvider.requestQuote(any()) }
            coVerify(exactly = 1) {
                swapkitApiProvider.requestQuote(
                    match { it.buyAsset == "BTC.BTC" && it.providers == listOf("MAYACHAIN_STREAMING") }
                )
            }
            coVerify(exactly = 1) {
                swapkitApiProvider.requestQuote(match { it.buyAsset == ETH_USDC && it.providers == listOf("SECOND") })
            }
        }

    /** One pair's request failing is that pair's providers' failure and never drops the other pair's quote. */
    @Test
    fun aFailedPairRequestNeverDropsTheOtherPairsQuote() =
        runBlocking<Unit> {
            val twoProviders = dataSource(listOf(SwapkitProviderConfig.MAYA, SECOND_PROVIDER))
            givenTwoPairQuotes()
            coEvery { swapkitApiProvider.requestQuote(match { it.buyAsset == ETH_USDC }) } throws
                swapkitError("sellAssetAmountTooSmall")

            val quotes = twoProviders.requestQuotes(pairs = differentPairs())

            assertIs<SwapkitSwapQuote>(quotes.getValue(SwapProvider.MAYA).getOrThrow())
            assertIs<QuoteLowAmountException>(quotes.getValue(SECOND_PROVIDER.provider).exceptionOrNull())
        }

    /** When every pair's request failed, the first failure fails the request as a whole. */
    @Test
    fun everyPairRequestFailingFailsTheRequest() =
        runBlocking<Unit> {
            val twoProviders = dataSource(listOf(SwapkitProviderConfig.MAYA, SECOND_PROVIDER))
            givenTwoPairQuotes()
            coEvery { swapkitApiProvider.requestQuote(match { it.buyAsset == "BTC.BTC" }) } throws
                swapkitError("sellAssetAmountTooSmall")
            coEvery { swapkitApiProvider.requestQuote(match { it.buyAsset == ETH_USDC }) } returns
                SwapkitQuoteResponseDto(routes = emptyList())

            assertFailsWith<QuoteLowAmountException> { twoProviders.requestQuotes(pairs = differentPairs()) }
        }

    /** When no provider answered with a route, the request fails as a whole. */
    @Test
    fun noRouteForAnyProviderFailsTheRequest() =
        runBlocking<Unit> {
            val twoProviders = dataSource(listOf(SwapkitProviderConfig.MAYA, SECOND_PROVIDER))
            givenQuote(routes = listOf(route(providers = listOf("CHAINFLIP"))))

            assertFailsWith<SwapRouteNotFoundException> { twoProviders.requestQuotes(pairs = bothProviders()) }
        }

    /** The status of a provider's swap is tracked with that provider's chain id when the record has none. */
    @Test
    fun theStatusIsTrackedWithTheChainIdOfTheSwapsProvider() =
        runBlocking<Unit> {
            val twoProviders = dataSource(listOf(SwapkitProviderConfig.MAYA, SECOND_PROVIDER))
            val trackRequest = SwapkitTrackRequestDto(hash = "deposittxid", chainId = "second")
            coEvery { swapkitApiProvider.track(trackRequest) } returns
                SwapkitTrackResponseDto(
                    status = SwapkitTrackStatus.SWAPPING,
                    fromAsset = "ZEC.ZEC",
                    toAsset = "BTC.BTC"
                )

            val status =
                twoProviders.checkSwapStatus(
                    metadata().copy(provider = SECOND_PROVIDER.provider.value, chainId = null),
                    supportedTokens = listOf(zec, btc)
                )

            assertEquals(SwapStatus.PROCESSING, status.status)
        }

    /** `/track` is keyed by the deposit transaction; slippage, deadline and fee come from the saved swap. */
    @Test
    fun theStatusIsTrackedByTheDepositTransaction() =
        runBlocking<Unit> {
            val trackRequest = SwapkitTrackRequestDto(hash = "deposittxid", chainId = "zcash")
            coEvery { swapkitApiProvider.track(trackRequest) } returns
                SwapkitTrackResponseDto(
                    status = SwapkitTrackStatus.SWAPPING,
                    fromAsset = "ZEC.ZEC",
                    fromAmount = BigDecimal("0.1"),
                    toAsset = "BTC.BTC",
                    toAmount = BigDecimal("0.007"),
                    toAddress = DESTINATION
                )
            val lastUpdated = Instant.ofEpochSecond(1_700_000_000)
            val deadline = Instant.ofEpochSecond(EXPIRATION)

            val status =
                dataSource.checkSwapStatus(
                    swapMetadata =
                        TransactionSwapMetadata(
                            depositAddress = MAYA_UA,
                            provider = "maya",
                            totalFees = Zatoshi(0),
                            totalFeesUsd = BigDecimal.ZERO,
                            lastUpdated = lastUpdated,
                            origin = SwapAssetTestFixture.zecSimpleAsset(),
                            destination = SwapAssetTestFixture.simpleAsset(),
                            mode = SwapMode.EXACT_INPUT,
                            status = SwapStatus.PENDING,
                            amountOutFormatted = BigDecimal("0.007"),
                            depositTxId = "deposittxid",
                            chainId = "zcash",
                            slippage = BigDecimal("2"),
                            deadline = deadline,
                            affiliateFee = BigDecimal("0.001"),
                        ),
                    supportedTokens = listOf(zec, btc)
                )

            assertEquals(SwapStatus.PROCESSING, status.status)
            assertEquals(BigDecimal("2"), status.maxSlippage)
            assertEquals(BigDecimal("0.001"), status.amountInFee)
            assertEquals(lastUpdated, status.timestamp)
            assertEquals(deadline.toKotlinInstant(), status.deadline)
        }

    /**
     * A fresh deposit `/track` has not seen answers `not_started` with blank assets and a zero amount: the swap
     * stays pending with the saved assets and the quoted amount, and polling continues.
     */
    @Test
    fun anUnseenDepositIsPendingWithTheSavedQuote() =
        runBlocking<Unit> {
            givenTrack(unseenDeposit())

            val status = dataSource.checkSwapStatus(metadata(), supportedTokens = listOf(zec, btc))

            assertEquals(SwapStatus.PENDING, status.status)
            assertEquals(zec, status.originAsset)
            assertEquals(btc, status.destinationAsset)
            assertEquals(BigDecimal("0.007"), status.amountOutFormatted)
            assertEquals(null, status.depositedAmountFormatted)
        }

    /** A blank `toAddress` and a zero `toAmount` are missing values: the quoted amount is kept. */
    @Test
    fun aBlankAddressAndAZeroAmountKeepTheQuotedValues() =
        runBlocking<Unit> {
            givenTrack(
                SwapkitTrackResponseDto(
                    status = SwapkitTrackStatus.SWAPPING,
                    fromAsset = "ZEC.ZEC",
                    fromAmount = BigDecimal("0.1"),
                    toAsset = "BTC.BTC",
                    toAmount = ZERO,
                    toAddress = " "
                )
            )

            val status = dataSource.checkSwapStatus(metadata(), supportedTokens = listOf(zec, btc))

            assertEquals(SwapStatus.PROCESSING, status.status)
            assertEquals(BigDecimal("0.007"), status.amountOutFormatted)
            assertEquals(BigDecimal("0.1"), status.depositedAmountFormatted)
        }

    /**
     * A deposit still unseen an hour past its deadline is reported as expired, not failed: the memo has no expiry
     * and Maya may still execute it. Expired is terminal; the detail screen checks the status again when opened.
     */
    @Test
    fun aDepositUnseenPastTheDeadlineAndGraceExpired() =
        runBlocking<Unit> {
            givenTrack(unseenDeposit())
            val deadline = Instant.ofEpochSecond(EXPIRATION)

            now = (deadline + Duration.ofMinutes(59)).toKotlinInstant()
            assertEquals(SwapStatus.PENDING, dataSource.checkSwapStatus(metadata(deadline), listOf(zec, btc)).status)

            now = (deadline + Duration.ofMinutes(61)).toKotlinInstant()
            val status = dataSource.checkSwapStatus(metadata(deadline), listOf(zec, btc))
            assertEquals(SwapStatus.EXPIRED, status.status)
            assertEquals(true, status.status.isTerminal)
        }

    /** A deposit `/track` has not seen yet shows the amount sent and the recipient saved with the swap. */
    @Test
    fun anUnseenDepositShowsTheSavedAmountAndRecipient() =
        runBlocking<Unit> {
            givenTrack(unseenDeposit())

            val status =
                dataSource.checkSwapStatus(
                    metadata().copy(amountInFormatted = BigDecimal("0.1"), destinationAddress = DESTINATION),
                    supportedTokens = listOf(zec, btc)
                )

            assertEquals(BigDecimal("0.1"), status.amountInFormatted)
            assertEquals(0, BigDecimal("3").compareTo(status.amountInUsd))
            assertEquals(DESTINATION, status.destinationAddress?.address)
        }

    /** A deposit `/track` has not seen yet: `not_started` with blank assets and a zero amount. */
    private fun unseenDeposit() =
        SwapkitTrackResponseDto(status = SwapkitTrackStatus.NOT_STARTED, fromAsset = "", toAsset = "", toAmount = ZERO)

    private fun givenTrack(response: SwapkitTrackResponseDto) {
        coEvery { swapkitApiProvider.track(SwapkitTrackRequestDto(hash = "deposittxid", chainId = "zcash")) } returns
            response
    }

    private fun metadata(deadline: Instant = Instant.ofEpochSecond(EXPIRATION)) =
        TransactionSwapMetadata(
            depositAddress = MAYA_UA,
            provider = "maya",
            totalFees = Zatoshi(0),
            totalFeesUsd = BigDecimal.ZERO,
            lastUpdated = Instant.ofEpochSecond(1_700_000_000),
            origin = SwapAssetTestFixture.zecSimpleAsset(),
            destination = SwapAssetTestFixture.simpleAsset(),
            mode = SwapMode.EXACT_INPUT,
            status = SwapStatus.PENDING,
            amountOutFormatted = BigDecimal("0.007"),
            depositTxId = "deposittxid",
            chainId = "zcash",
            slippage = BigDecimal("2"),
            deadline = deadline,
            affiliateFee = BigDecimal("0.001"),
        )

    private fun dataSource(configs: List<SwapkitProviderConfig>) =
        SwapkitSwapDataSource(
            configs = configs,
            swapkitApiProvider = swapkitApiProvider,
            tokenIconProvider = mockk<TokenIconProvider>(relaxed = true),
            tokenNameProvider = mockk<TokenNameProvider>(relaxed = true),
            blockchainProvider = mockk<BlockchainProvider>(relaxed = true),
            addressResolver = SwapAddressResolver(synchronizerProvider),
            clock =
                object : Clock {
                    override fun now() = this@SwapkitSwapDataSourceTest.now
                }
        )

    /** Maya's quote of one request, or the failure that kept Maya from offering one. */
    private suspend fun requestQuote(destinationAsset: SwapkitSwapAsset = btc) =
        dataSource
            .requestQuotes(
                pairs =
                    mapOf(SwapProvider.MAYA to SwapkitQuotePair(originAsset = zec, destinationAsset = destinationAsset))
            ).getValue(SwapProvider.MAYA)
            .getOrThrow()

    private suspend fun SwapkitSwapDataSource.requestQuotes(pairs: Map<SwapProvider, SwapkitQuotePair>) =
        requestQuotes(
            amount = BigDecimal("0.1"),
            refundAddress = REFUND,
            destinationAddress = DESTINATION,
            pairs = pairs,
            slippage = BigDecimal("2"),
        )

    private fun bothProviders() =
        mapOf(
            SwapProvider.MAYA to SwapkitQuotePair(originAsset = zec, destinationAsset = btc),
            SECOND_PROVIDER.provider to SwapkitQuotePair(originAsset = zec, destinationAsset = btc),
        )

    private fun differentPairs() =
        mapOf(
            SwapProvider.MAYA to SwapkitQuotePair(originAsset = zec, destinationAsset = btc),
            SECOND_PROVIDER.provider to
                SwapkitQuotePair(originAsset = zec, destinationAsset = mayaAsset(tokenTicker = "usdc", ETH_USDC)),
        )

    /** Maya's route of ZEC to BTC and the second provider's route of ZEC to [ETH_USDC], each answering its pair. */
    private fun givenTwoPairQuotes() {
        givenQuote()
        coEvery { swapkitApiProvider.requestQuote(match { it.buyAsset == "BTC.BTC" }) } returns
            SwapkitQuoteResponseDto(routes = listOf(route()))
        coEvery { swapkitApiProvider.requestQuote(match { it.buyAsset == ETH_USDC }) } returns
            SwapkitQuoteResponseDto(
                routes = listOf(route(providers = listOf("SECOND")).copy(routeId = "usdc-route", buyAsset = ETH_USDC))
            )
        coEvery { swapkitApiProvider.buildSwap(match { it.routeId == "usdc-route" }) } returns
            swapResponse(memo = USDC_MEMO)
    }

    private fun givenQuote(
        routes: List<SwapkitRouteDto> = listOf(route()),
        swap: SwapkitSwapResponseDto = swapResponse(),
        catalog: List<String> = listOf("ZEC.ZEC", "BTC.BTC"),
    ) {
        coEvery { swapkitApiProvider.requestQuote(any()) } returns SwapkitQuoteResponseDto(routes = routes)
        coEvery { swapkitApiProvider.buildSwap(any()) } returns swap
        coEvery { swapkitApiProvider.getSupportedTokens("MAYACHAIN") } returns tokens(catalog)
    }

    private fun tokens(catalog: List<String>) =
        SwapkitTokensResponseDto(
            tokens =
                catalog.map { identifier ->
                    SwapkitTokenDto(chain = identifier.substringBefore('.'), identifier = identifier, decimals = 8)
                }
        )

    private fun route(providers: List<String> = listOf("MAYACHAIN_STREAMING")) =
        SwapkitRouteDto(
            routeId = "route-id",
            providers = providers,
            sellAsset = "ZEC.ZEC",
            buyAsset = "BTC.BTC",
            sellAmount = BigDecimal("0.1"),
            expectedBuyAmount = BigDecimal("0.0073"),
            expectedBuyAmountMaxSlippage = BigDecimal("0.00714956"),
            fees =
                listOf(
                    SwapkitFeeDto(type = "inbound", amount = BigDecimal("0.0006"), asset = "ZEC.ZEC"),
                    SwapkitFeeDto(type = "outbound", amount = BigDecimal("0.00001"), asset = "BTC.BTC"),
                    SwapkitFeeDto(type = "affiliate", amount = BigDecimal("0.000001"), asset = "BTC.BTC"),
                ),
            meta =
                SwapkitMetaDto(
                    assets =
                        listOf(
                            SwapkitMetaAssetDto(asset = "ZEC.ZEC", price = BigDecimal("30")),
                            SwapkitMetaAssetDto(asset = "BTC.BTC", price = BigDecimal("100000")),
                        )
                )
        )

    private fun swapResponse(
        shieldedMemo: SwapkitShieldedMemoDto? = SwapkitShieldedMemoDto(unifiedAddress = MAYA_UA),
        txHint: String = "transferWithMemo",
        memo: String = MEMO,
        inboundAddress: String? = MAYA_VAULT,
    ) = SwapkitSwapResponseDto(
        swapId = "swap-id",
        targetAddress = MAYA_VAULT,
        inboundAddress = inboundAddress,
        memo = memo,
        shieldedMemo = shieldedMemo,
        txHint = txHint,
        expiration = BigDecimal(EXPIRATION),
    )

    private fun swapkitError(code: String, status: Int = 400): OhttpSwapkitErrorException =
        OhttpSwapkitErrorException(status = status, error = SwapkitErrorDto(error = code), url = QUOTE_URL)

    private fun gatewayError(status: Int): OhttpSwapkitErrorException =
        OhttpSwapkitErrorException(status = status, error = null, url = QUOTE_URL)

    private fun mayaAsset(tokenTicker: String, assetId: String) =
        SwapkitSwapAsset(
            provider = SwapProvider.MAYA,
            tokenTicker = tokenTicker,
            tokenName = stringRes(tokenTicker.uppercase()),
            tokenIcon = imageRes(0),
            blockchain = SwapAssetTestFixture.blockchain(tokenTicker),
            usdPrice = BigDecimal("30"),
            assetId = assetId,
            decimals = 8,
        )

    private companion object {
        const val QUOTE_URL = "https://swapkit.zodl.com/v3/quote"
        const val HEALTH_CONTEXT_FILE = "co.electriccoin.lightwallet.client.health.OhttpHealthContextKt"
        const val MAYA_VAULT = "t1mayavault"
        const val MAYA_UA = "u1mayamemo"
        const val REFUND = "u1refund"
        const val DESTINATION = "bc1qdestination"
        const val MEMO = "=:b:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"
        const val EXPIRATION = 1_800_000_000L
        const val BOTH_QUOTES_REACH_THE_CATALOG_MS = 100L
        const val ETH_USDC = "ETH.USDC-0XA0B86991C6218B36C1D19D4A2E9EB0CE3606EB48"
        const val USDC_MEMO = "=:$ETH_USDC:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"
        val ZERO: BigDecimal = BigDecimal.ZERO

        /**
         * A stand-in for a second SwapKit-routed provider, tagged with another app-side provider so its results can
         * be told apart from Maya's; its memo rules are Maya's.
         */
        val SECOND_PROVIDER =
            SwapkitProviderConfig.MAYA.copy(
                provider = SwapProvider.NEAR,
                tokensNamespace = "SECOND",
                quoteProviders = listOf("SECOND"),
                trackChainId = "second",
            )
    }
}
