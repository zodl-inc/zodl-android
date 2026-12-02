package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchType
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitErrorDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitFeeDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitMetaAssetDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitMetaDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitQuoteRequestDto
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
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

    /**
     * A route selling or buying another asset than the pair asked for is a mismatch, before `/v3/swap` is asked: a
     * route selling another asset an origin mismatch, one buying another a destination mismatch.
     */
    @Test
    fun aRouteForAnotherPairIsRejected() =
        runBlocking<Unit> {
            givenQuote(routes = listOf(route().copy(sellAsset = "BTC.BTC")))
            val anotherOrigin = assertFailsWith<SwapQuoteMismatchException> { requestQuote() }
            assertEquals(SwapQuoteMismatchType.ORIGIN_ASSET, anotherOrigin.type)

            givenQuote(routes = listOf(route().copy(buyAsset = "ETH.ETH")))
            val anotherDestination = assertFailsWith<SwapQuoteMismatchException> { requestQuote() }
            assertEquals(SwapQuoteMismatchType.DESTINATION_ASSET, anotherDestination.type)

            coVerify(exactly = 0) { swapkitApiProvider.buildSwap(any()) }
        }

    /** The route's pair is matched ignoring case, as SwapKit may echo the identifiers in another case. */
    @Test
    fun theRoutePairIsMatchedIgnoringCase() =
        runBlocking<Unit> {
            givenQuote(routes = listOf(route().copy(sellAsset = "zec.zec", buyAsset = "btc.btc")))

            assertEquals(SwapProvider.MAYA, requestQuote().provider)
        }

    /**
     * A quote whose meta prices no ZEC converts at the catalog's ZEC price: the amount sold, the rate and the fees
     * in ZEC are all at that price.
     */
    @Test
    fun withoutAQuotePriceOfZecTheCatalogPriceIsUsed() =
        runBlocking<Unit> {
            val btcOnlyMeta =
                SwapkitMetaDto(assets = listOf(SwapkitMetaAssetDto(asset = "BTC.BTC", price = BigDecimal("100000"))))
            givenQuote(routes = listOf(route().copy(meta = btcOnlyMeta)))
            val catalogZec = zec.copy(usdPrice = BigDecimal("50"))

            val quote =
                assertIs<SwapkitSwapQuote>(
                    dataSource
                        .requestQuotes(pairs = mapOf(SwapProvider.MAYA to SwapkitQuotePair(catalogZec, btc)))
                        .getValue(SwapProvider.MAYA)
                        .getOrThrow()
                )

            assertEquals(0, BigDecimal("50").compareTo(quote.zecExchangeRate))
            assertEquals(0, BigDecimal("5").compareTo(quote.amountInUsd))
            assertEquals(Zatoshi(2_200_000), quote.getTotalFeesZatoshi(null))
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
                            .copy(routeId = "second-route", expectedBuyAmount = BigDecimal("0.0072")),
                    )
            )

            val quotes = twoProviders.requestQuotes(pairs = bothProviders())

            assertEquals(setOf(SwapProvider.MAYA, SECOND_PROVIDER.provider), quotes.keys)
            assertEquals(SwapProvider.MAYA, quotes.getValue(SwapProvider.MAYA).getOrThrow().provider)
            val second = quotes.getValue(SECOND_PROVIDER.provider).getOrThrow()
            assertEquals(SECOND_PROVIDER.provider, second.provider)
            assertEquals(BigDecimal("0.0072"), second.amountOutFormatted)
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

    /**
     * An amount entered in USD carries more digits than ZEC has: the request names it at ZEC's eight decimals,
     * extra digits dropped, and the quote sells that amount, in zatoshi.
     */
    @Test
    fun aSellAmountBeyondZecPrecisionIsRequestedAtEightDecimals() =
        runBlocking<Unit> {
            val requests = givenQuoteRecordingRequests(route().copy(sellAmount = BigDecimal("0.12345678")))

            val quote = requestQuoteOf(BigDecimal("0.123456789987654321"))

            assertEquals(listOf("0.12345678"), requests.map { it.sellAmount })
            assertEquals(BigDecimal("0.12345678"), quote.amountInFormatted)
            assertEquals(0, BigDecimal("12345678").compareTo(quote.amountIn))
        }

    /** Neither a large nor a tiny amount is ever requested in exponent notation. */
    @Test
    fun aSellAmountIsNeverRequestedInExponentNotation() =
        runBlocking<Unit> {
            val requests = givenQuoteRecordingRequests(route())

            listOf("1E+3", "1E-8", "1.5E-7", "12345.678901234").map(::BigDecimal).forEach {
                dataSource.requestQuotes(amount = it, pairs = mayaPair())
            }

            assertEquals(
                listOf("1000", "0.00000001", "0.00000015", "12345.67890123"),
                requests.map { it.sellAmount }
            )
        }

    /** A quote selling another amount than the one requested is a mismatch, whether the route or the swap says so. */
    @Test
    fun aQuoteSellingAnotherAmountIsARequestedAmountMismatch() =
        runBlocking<Unit> {
            givenQuote(routes = listOf(route().copy(sellAmount = BigDecimal("0.2"))))
            val byRoute = assertFailsWith<SwapQuoteMismatchException> { requestQuote() }
            assertEquals(SwapQuoteMismatchType.REQUESTED_AMOUNT, byRoute.type)

            givenQuote(swap = swapResponse().copy(sellAmount = BigDecimal("0.10000001")))
            val bySwap = assertFailsWith<SwapQuoteMismatchException> { requestQuote() }
            assertEquals(SwapQuoteMismatchType.REQUESTED_AMOUNT, bySwap.type)
        }

    /** A sell amount equal to the request at ZEC's eight decimals is the requested amount. */
    @Test
    fun aSellAmountEqualAtEightDecimalsIsAccepted() =
        runBlocking<Unit> {
            givenQuote(routes = listOf(route().copy(sellAmount = BigDecimal("0.100000001"))))

            val quote = requestQuote()

            assertEquals(BigDecimal("0.1"), quote.amountInFormatted)
            assertEquals(0, BigDecimal("10000000").compareTo(quote.amountIn))
        }

    /** The zatoshi amount is ZEC's own, whatever decimals `/tokens` reports for ZEC. */
    @Test
    fun theZatoshiAmountIgnoresTheDecimalsTokensReportsForZec() =
        runBlocking<Unit> {
            givenQuote()
            listOf(9, 7).forEach { decimals ->
                val pair = SwapkitQuotePair(originAsset = zec.copy(decimals = decimals), destinationAsset = btc)
                val quote =
                    dataSource
                        .requestQuotes(pairs = mapOf(SwapProvider.MAYA to pair))
                        .getValue(SwapProvider.MAYA)
                        .getOrThrow()

                assertEquals(0, BigDecimal("10000000").compareTo(quote.amountIn), "decimals $decimals")
            }
        }

    /** The ZEC asset of the catalog has ZEC's decimals, whatever `/tokens` reports for it. */
    @Test
    fun theCatalogZecAssetHasZecsDecimalsWhateverTokensReports() =
        runBlocking<Unit> {
            listOf(9, 7).forEach { decimals ->
                val catalog = dataSource(listOf(SwapkitProviderConfig.MAYA))
                coEvery { swapkitApiProvider.getSupportedTokens("MAYACHAIN") } returns
                    SwapkitTokensResponseDto(
                        tokens =
                            listOf(
                                SwapkitTokenDto(identifier = "ZEC.ZEC", decimals = decimals),
                                SwapkitTokenDto(identifier = "BTC.BTC", decimals = 6),
                            )
                    )
                coEvery { swapkitApiProvider.getPrices(any()) } returns emptyList()

                val assets = catalog.getSupportedTokens(SwapProvider.MAYA).associateBy { it.assetId }

                assertEquals(8, assets.getValue("ZEC.ZEC").decimals, "decimals $decimals")
                assertEquals(6, assets.getValue("BTC.BTC").decimals)
            }
        }

    /** A slippage floor far below the expected amount less the requested slippage is a mismatch, as for NEAR. */
    @Test
    fun aSlippageFloorBelowTheRequestedSlippageIsAMismatch() =
        runBlocking<Unit> {
            givenQuote(swap = swapResponse().copy(expectedBuyAmountMaxSlippage = BigDecimal("0.00001")))

            val rejection = assertFailsWith<SwapQuoteMismatchException> { requestQuote() }

            assertEquals(SwapQuoteMismatchType.SLIPPAGE_EXCEEDED, rejection.type)
            assertEquals("maya", rejection.provider)
        }

    /** A floor of 1 for an expected 100 at 1% slippage is far below the bound of 99. */
    @Test
    fun aFloorOfOneForAnExpectedHundredAtOnePercentIsRejected() {
        val rejection =
            assertFailsWith<SwapQuoteMismatchException> {
                requireSwapkitFloorWithinSlippage(BigDecimal.ONE, BigDecimal(100), BigDecimal.ONE, decimals = 8)
            }
        assertEquals(SwapQuoteMismatchType.SLIPPAGE_EXCEEDED, rejection.type)
    }

    /** The floor may sit at the bound or one base unit under it, never two. */
    @Test
    fun aFloorAtTheSlippageBoundOrOneUnitUnderIsAccepted() {
        fun check(floor: String) =
            requireSwapkitFloorWithinSlippage(BigDecimal(floor), BigDecimal(100), BigDecimal.ONE, decimals = 8)

        check("99")
        check("98.99999999")
        assertFailsWith<SwapQuoteMismatchException> { check("98.99999998") }
    }

    /**
     * At every slippage the form offers and for buy assets of 6, 8 and 18 decimals, the floor may sit at the bound
     * (the expected amount less the slippage, rounded down to a base unit) or one base unit under it, never two.
     */
    @Test
    fun theSlippageFloorBoundaryHoldsAtEverySlippageAndDecimals() {
        for (slippage in listOf("0.5", "1", "2", "3").map(::BigDecimal)) {
            for (decimals in listOf(6, 8, 18)) {
                val expected = BigDecimal("12.345678901234567891").setScale(decimals, RoundingMode.DOWN)
                val bound =
                    expected
                        .movePointRight(decimals)
                        .multiply(BigDecimal(100) - slippage)
                        .divide(BigDecimal(100), 0, RoundingMode.DOWN)

                fun check(unitsUnder: Long) =
                    requireSwapkitFloorWithinSlippage(
                        minAmountOutFormatted = (bound - BigDecimal(unitsUnder)).movePointLeft(decimals),
                        amountOutFormatted = expected,
                        slippage = slippage,
                        decimals = decimals
                    )

                val case = "$slippage% at $decimals decimals"
                check(0)
                check(1)
                val rejection = assertFailsWith<SwapQuoteMismatchException>(case) { check(2) }
                assertEquals(SwapQuoteMismatchType.SLIPPAGE_EXCEEDED, rejection.type, case)
            }
        }
    }

    /**
     * A missing, zero or negative amount makes the quote unusable, never a mismatch: nothing safe can be built
     * from it, so it is dropped like a quote without a route.
     */
    @Test
    fun aNonPositiveOrMissingAmountMakesTheQuoteUnusable() =
        runBlocking<Unit> {
            listOf(
                route().copy(expectedBuyAmountMaxSlippage = BigDecimal.ZERO),
                route().copy(expectedBuyAmountMaxSlippage = BigDecimal("-1")),
                route().copy(expectedBuyAmountMaxSlippage = null),
                route().copy(expectedBuyAmount = BigDecimal.ZERO),
                route().copy(expectedBuyAmount = null),
                route().copy(sellAmount = BigDecimal("-0.1")),
                route().copy(sellAmount = null),
            ).forEach { route ->
                givenQuote(routes = listOf(route))
                assertFailsWith<SwapQuoteUnusableException>(route.toString()) { requestQuote() }
            }
        }

    /** Amounts the route leaves out are read from `/v3/swap`, as iOS does. */
    @Test
    fun amountsTheRouteLeavesOutAreReadFromTheSwap() =
        runBlocking<Unit> {
            givenQuote(
                routes = listOf(route().copy(sellAmount = null, expectedBuyAmount = null)),
                swap = swapResponse().copy(sellAmount = BigDecimal("0.1"), expectedBuyAmount = BigDecimal("0.00725"))
            )

            val quote = requestQuote()

            assertEquals(BigDecimal("0.1"), quote.amountInFormatted)
            assertEquals(BigDecimal("0.00725"), quote.amountOutFormatted)
        }

    /** An expiration that is not a positive epoch falls back to the route lifetime; milliseconds are still read. */
    @Test
    fun anExpirationThatIsNotAPositiveEpochFallsBackToTheRouteLifetime() =
        runBlocking<Unit> {
            val fallback = now + 75.minutes
            listOf(null, BigDecimal.ZERO, BigDecimal("-5"), BigDecimal("1E+30")).forEach { expiration ->
                givenQuote(swap = swapResponse().copy(expiration = expiration))
                assertEquals(fallback, requestQuote().deadline, "expiration $expiration")
            }

            givenQuote(swap = swapResponse().copy(expiration = BigDecimal(EXPIRATION * 1000)))
            assertEquals(kotlin.time.Instant.fromEpochSeconds(EXPIRATION), requestQuote().deadline)
        }

    /** A `swapId` longer than any real one is not kept, so it is never persisted. */
    @Test
    fun anOverlongSwapIdIsNotKept() =
        runBlocking<Unit> {
            givenQuote(swap = swapResponse().copy(swapId = "s".repeat(256)))
            assertEquals("s".repeat(256), requestQuote().swapId)

            givenQuote(swap = swapResponse().copy(swapId = "s".repeat(257)))
            assertNull(requestQuote().swapId)
        }

    /** Without any ZEC price the USD value of the amount sold is unknown rather than zero. */
    @Test
    fun anUnknownZecPriceLeavesTheUsdValueUnknown() =
        runBlocking<Unit> {
            val unpricedZec = zec.copy(usdPrice = null)
            givenQuote(routes = listOf(route().copy(meta = null)))

            val quote =
                dataSource
                    .requestQuotes(
                        pairs = mapOf(SwapProvider.MAYA to SwapkitQuotePair(unpricedZec, destinationAsset = btc))
                    ).getValue(SwapProvider.MAYA)
                    .getOrThrow()

            assertNull(quote.amountInUsd)
            assertNull(quote.getTotalUsd(null))
            assertNull(quote.zecExchangeRate)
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

    private suspend fun SwapkitSwapDataSource.requestQuotes(
        pairs: Map<SwapProvider, SwapkitQuotePair>,
        amount: BigDecimal = BigDecimal("0.1"),
    ) = requestQuotes(
        amount = amount,
        refundAddress = REFUND,
        destinationAddress = DESTINATION,
        pairs = pairs,
        slippage = BigDecimal("2"),
    )

    /** Maya's quote of selling [amount]. */
    private suspend fun requestQuoteOf(amount: BigDecimal) =
        dataSource
            .requestQuotes(amount = amount, pairs = mayaPair())
            .getValue(SwapProvider.MAYA)
            .getOrThrow()

    private fun mayaPair() = mapOf(SwapProvider.MAYA to SwapkitQuotePair(originAsset = zec, destinationAsset = btc))

    /** Answers every quote request with [route] and returns the requests sent, in order. */
    private fun givenQuoteRecordingRequests(route: SwapkitRouteDto): List<SwapkitQuoteRequestDto> {
        givenQuote(routes = listOf(route))
        val requests = mutableListOf<SwapkitQuoteRequestDto>()
        coEvery { swapkitApiProvider.requestQuote(capture(requests)) } returns
            SwapkitQuoteResponseDto(routes = listOf(route))
        return requests
    }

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
            expectedBuyAmount = BigDecimal("0.00724"),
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
}

private const val QUOTE_URL = "https://swapkit.zodl.com/v3/quote"

private const val MAYA_VAULT = "t1mayavault"

private const val MAYA_UA = "u1mayamemo"

private const val REFUND = "u1refund"

private const val DESTINATION = "bc1qdestination"

private const val MEMO = "=:b:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"

private const val EXPIRATION = 1_800_000_000L

private const val BOTH_QUOTES_REACH_THE_CATALOG_MS = 100L

private const val ETH_USDC = "ETH.USDC-0XA0B86991C6218B36C1D19D4A2E9EB0CE3606EB48"

private const val USDC_MEMO = "=:$ETH_USDC:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"

private val ZERO: BigDecimal = BigDecimal.ZERO

/**
 * A stand-in for a second SwapKit-routed provider, tagged with another app-side provider so its results can
 * be told apart from Maya's; its memo rules are Maya's.
 */
private val SECOND_PROVIDER =
    SwapkitProviderConfig.MAYA.copy(
        provider = SwapProvider.NEAR,
        tokensNamespace = "SECOND",
        quoteProviders = listOf("SECOND"),
        trackChainId = "second",
    )
