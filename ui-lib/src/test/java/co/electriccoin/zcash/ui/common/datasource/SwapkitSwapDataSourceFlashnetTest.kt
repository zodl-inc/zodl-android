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
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.toKotlinInstant

/**
 * Flashnet next to Maya in one [SwapkitSwapDataSource] of both configs, as it runs once it is added back to
 * [SwapkitProviderConfig.ALL]: both are asked by one `/v3/quote`, a Flashnet quote is offered only as a shielded memo
 * deposit passing the memo guard, which rejects every one while Flashnet's memo amount precision is unconfirmed, its
 * absence or failure never affects Maya, and its catalog leaves out tokenized stocks.
 */
class SwapkitSwapDataSourceFlashnetTest {
    private val swapkitApiProvider = mockk<SwapkitApiProvider>()
    private val walletSynchronizer =
        mockk<Synchronizer> {
            coEvery { validateAddress(any()) } returns AddressType.Unified
            coEvery { validateAddress(VAULT) } returns AddressType.Transparent
        }
    private val synchronizerProvider =
        mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns walletSynchronizer }
    private val now: kotlin.time.Instant = Instant.ofEpochSecond(1_700_000_000).toKotlinInstant()
    private val dataSource = dataSource(MAYA_AND_FLASHNET)

    private val mayaZec = asset(SwapProvider.MAYA, tokenTicker = "zec", assetId = "ZEC.ZEC")
    private val mayaBtc = asset(SwapProvider.MAYA, tokenTicker = "btc", assetId = "BTC.BTC")
    private val flashnetZec = asset(SwapProvider.FLASHNET, tokenTicker = "zec", assetId = "ZEC.ZEC")
    private val flashnetBtc = asset(SwapProvider.FLASHNET, tokenTicker = "btc", assetId = "BTC.BTC")

    /** Flashnet is off: the active providers are Maya alone, and the Flashnet config stays defined to re-enable. */
    @Test
    fun flashnetIsNotAnActiveProvider() {
        assertEquals(listOf(SwapkitProviderConfig.MAYA), SwapkitProviderConfig.ALL)
        assertEquals(listOf(SwapProvider.MAYA), dataSource(SwapkitProviderConfig.ALL).providers)
        assertNull(SwapkitProviderConfig.FLASHNET.memoAmountDecimals)
    }

    /**
     * One `/v3/quote` names both Maya's and Flashnet's quote providers, and each answering provider gets its own
     * result. Flashnet's memo amount precision is unconfirmed, so its quote is unusable however valid its memo looks,
     * and Maya's is offered.
     */
    @Test
    fun oneQuoteRequestCarriesMayaAndFlashnet() =
        runBlocking<Unit> {
            givenMayaAndFlashnetRoutes()

            val quotes = requestQuotes()

            assertEquals(setOf(SwapProvider.MAYA, SwapProvider.FLASHNET), quotes.keys)
            val maya = quotes.getValue(SwapProvider.MAYA).getOrThrow()
            assertEquals(VAULT, maya.depositAddress.address)
            assertEquals(MAYA_UA, maya.depositMemoAddress?.address)
            assertIs<SwapQuoteUnusableException>(quotes.getValue(SwapProvider.FLASHNET).exceptionOrNull())
            coVerify(exactly = 1) { swapkitApiProvider.requestQuote(any()) }
            coVerify(exactly = 1) {
                swapkitApiProvider.requestQuote(match { it.providers == listOf("MAYACHAIN_STREAMING", "FLASHNET") })
            }
        }

    /** Once its memo amount precision is configured, a Flashnet memo passing the guard is offered as a quote. */
    @Test
    fun aFlashnetQuoteIsOfferedOnceItsMemoUnitsAreConfigured() =
        runBlocking<Unit> {
            givenMayaAndFlashnetRoutes()
            val configured =
                dataSource(
                    listOf(SwapkitProviderConfig.MAYA, SwapkitProviderConfig.FLASHNET.copy(memoAmountDecimals = 8))
                )

            val quotes = requestQuotes(configured)

            val flashnet = assertIs<SwapkitSwapQuote>(quotes.getValue(SwapProvider.FLASHNET).getOrThrow())
            assertEquals(SwapProvider.FLASHNET, flashnet.provider)
            assertEquals(VAULT, flashnet.depositAddress.address)
            assertEquals(FLASHNET_UA, flashnet.depositMemoAddress.address)
            assertEquals(FLASHNET_MEMO, flashnet.depositMemo)
            assertEquals("zcash", flashnet.trackingChainId)
        }

    /** Flashnet answering with no route has no entry; Maya's quote is offered alone and no error is raised. */
    @Test
    fun anAbsentFlashnetRouteLeavesOnlyMaya() =
        runBlocking<Unit> {
            givenMayaAndFlashnetRoutes(routes = listOf(route(MAYA_PROVIDER, MAYA_ROUTE)))

            val quotes = requestQuotes()

            assertEquals(setOf(SwapProvider.MAYA), quotes.keys)
            assertIs<SwapkitSwapQuote>(quotes.getValue(SwapProvider.MAYA).getOrThrow())
            coVerify(exactly = 0) { swapkitApiProvider.buildSwap(match { it.routeId == FLASHNET_ROUTE }) }
        }

    /**
     * A Flashnet swap without a shielded memo note address is unusable, whatever transparent vault it names, and
     * never affects Maya's quote.
     */
    @Test
    fun aFlashnetSwapWithoutAShieldedDepositIsNeverOffered() =
        runBlocking<Unit> {
            givenMayaAndFlashnetRoutes()
            givenFlashnetSwap(swapResponse(depositAddress = null, memo = FLASHNET_MEMO))

            val quotes = requestQuotes()

            assertIs<SwapkitSwapQuote>(quotes.getValue(SwapProvider.MAYA).getOrThrow())
            assertIs<SwapQuoteUnusableException>(quotes.getValue(SwapProvider.FLASHNET).exceptionOrNull())
        }

    /** A Flashnet swap paid by a plain transfer, not a memo deposit, is unusable even naming a unified address. */
    @Test
    fun aFlashnetSimpleTransferSwapIsNeverOffered() =
        runBlocking<Unit> {
            givenMayaAndFlashnetRoutes()
            givenFlashnetSwap(swapResponse(FLASHNET_UA, memo = FLASHNET_MEMO, txHint = "simpleTransfer"))

            val quotes = requestQuotes()

            assertIs<SwapkitSwapQuote>(quotes.getValue(SwapProvider.MAYA).getOrThrow())
            assertIs<SwapQuoteUnusableException>(quotes.getValue(SwapProvider.FLASHNET).exceptionOrNull())
        }

    /** A Flashnet memo refunding to another address fails the memo guard and is rejected for Flashnet alone. */
    @Test
    fun aFlashnetMemoFailingTheGuardIsRejected() =
        runBlocking<Unit> {
            givenMayaAndFlashnetRoutes()
            givenFlashnetSwap(swapResponse(FLASHNET_UA, memo = FOREIGN_REFUND_MEMO))

            val quotes = requestQuotes()

            assertIs<SwapkitSwapQuote>(quotes.getValue(SwapProvider.MAYA).getOrThrow())
            val rejected =
                assertIs<SwapQuoteMismatchException.Rejected>(quotes.getValue(SwapProvider.FLASHNET).exceptionOrNull())
            assertEquals(SwapQuoteMismatchType.REFUND_ADDRESS, rejected.type)
            assertEquals(SwapProvider.FLASHNET.value, rejected.provider)
        }

    /** A Flashnet memo naming its asset by Maya's short code is rejected: Flashnet has none, so `b` is no asset. */
    @Test
    fun aFlashnetMemoNamingAMayaShortCodeIsRejected() =
        runBlocking<Unit> {
            givenMayaAndFlashnetRoutes()
            givenFlashnetSwap(swapResponse(FLASHNET_UA, memo = MAYA_MEMO))

            val quotes = requestQuotes()

            assertIs<SwapkitSwapQuote>(quotes.getValue(SwapProvider.MAYA).getOrThrow())
            val rejected =
                assertIs<SwapQuoteMismatchException.Rejected>(quotes.getValue(SwapProvider.FLASHNET).exceptionOrNull())
            assertEquals(SwapQuoteMismatchType.DESTINATION_ASSET, rejected.type)
        }

    /**
     * Flashnet's catalog leaves out the Robinhood chain and the Solana xStocks, dotted tickers included, by product
     * choice, and keeps natives and stablecoins, including a Solana token whose ticker merely ends in `x`.
     */
    @Test
    fun flashnetTokenizedStocksAreNotOffered() =
        runBlocking<Unit> {
            val offeredIds = listOf("ZEC.ZEC", "BTC.BTC", "SOL.SOL", SOL_USDC, SOL_FLUX)
            val listed =
                offeredIds +
                    listOf(
                        "SOL.AAPLx-XsbEhLAtcf6HdfpFZ5xEetCGj6vsvqx9hrsnfJ2E2K",
                        "SOL.SPYx-XsoCS1TfEyfFhfvj8EtZ528L3CaKBDBRqRapnBbDF2W",
                        "SOL.BRK.Bx-Xs6B6zawENwAbWVi7w92rjazLuAr5Az59qgWKcNb45x",
                        "HOOD.ETH",
                        "HOOD.USDG",
                        "HOOD.TSLA-0X0000000000000000000000000000000000000001",
                    )
            coEvery { swapkitApiProvider.getSupportedTokens("FLASHNET") } returns tokens(listed)
            coEvery { swapkitApiProvider.getPrices(any()) } returns emptyList()

            val offered = dataSource.getSupportedTokens(SwapProvider.FLASHNET)

            assertEquals(offeredIds, offered.map { it.assetId })
            assertTrue(offered.all { assertIs<SwapkitSwapAsset>(it).provider == SwapProvider.FLASHNET })
            coVerify(exactly = 1) { swapkitApiProvider.getPrices(offeredIds) }
        }

    /** A Flashnet swap's status is tracked through Flashnet's config, which a Maya-only source does not have. */
    @Test
    fun aFlashnetSwapStatusIsTrackedWithFlashnetsConfig() =
        runBlocking<Unit> {
            val trackRequest = SwapkitTrackRequestDto(hash = "deposittxid", chainId = "zcash")
            coEvery { swapkitApiProvider.track(trackRequest) } returns
                SwapkitTrackResponseDto(
                    status = SwapkitTrackStatus.COMPLETED,
                    fromAsset = "ZEC.ZEC",
                    toAsset = "BTC.BTC"
                )
            val supportedTokens = listOf(flashnetZec, flashnetBtc)

            val status = dataSource.checkSwapStatus(flashnetSwap(), supportedTokens)

            assertEquals(SwapStatus.SUCCESS, status.status)
            assertEquals(flashnetBtc, status.destinationAsset)
            coVerify(exactly = 1) { swapkitApiProvider.track(trackRequest) }
            assertFailsWith<IllegalArgumentException> {
                dataSource(listOf(SwapkitProviderConfig.MAYA)).checkSwapStatus(flashnetSwap(), supportedTokens)
            }
        }

    private suspend fun requestQuotes(source: SwapkitSwapDataSource = dataSource) =
        source.requestQuotes(
            amount = BigDecimal("0.1"),
            refundAddress = REFUND,
            destinationAddress = DESTINATION,
            pairs =
                mapOf(
                    SwapProvider.MAYA to SwapkitQuotePair(originAsset = mayaZec, destinationAsset = mayaBtc),
                    SwapProvider.FLASHNET to
                        SwapkitQuotePair(originAsset = flashnetZec, destinationAsset = flashnetBtc),
                ),
            slippage = BigDecimal("2"),
        )

    /** Maya's and Flashnet's routes of ZEC to BTC, each built into a shielded memo deposit to its own address. */
    private fun givenMayaAndFlashnetRoutes(
        routes: List<SwapkitRouteDto> =
            listOf(route(MAYA_PROVIDER, MAYA_ROUTE), route(FLASHNET_PROVIDER, FLASHNET_ROUTE))
    ) {
        coEvery { swapkitApiProvider.requestQuote(any()) } returns SwapkitQuoteResponseDto(routes = routes)
        coEvery { swapkitApiProvider.buildSwap(match { it.routeId == MAYA_ROUTE }) } returns
            swapResponse(MAYA_UA, memo = MAYA_MEMO)
        givenFlashnetSwap(swapResponse(FLASHNET_UA, memo = FLASHNET_MEMO))
        coEvery { swapkitApiProvider.getSupportedTokens("MAYACHAIN") } returns tokens(listOf("ZEC.ZEC", "BTC.BTC"))
        coEvery { swapkitApiProvider.getSupportedTokens("FLASHNET") } returns tokens(listOf("ZEC.ZEC", "BTC.BTC"))
    }

    private fun givenFlashnetSwap(response: SwapkitSwapResponseDto) {
        coEvery { swapkitApiProvider.buildSwap(match { it.routeId == FLASHNET_ROUTE }) } returns response
    }

    private fun tokens(catalog: List<String>) =
        SwapkitTokensResponseDto(
            tokens =
                catalog.map { identifier ->
                    SwapkitTokenDto(chain = identifier.substringBefore('.'), identifier = identifier, decimals = 8)
                }
        )

    private fun route(provider: String, routeId: String) =
        SwapkitRouteDto(
            routeId = routeId,
            providers = listOf(provider),
            sellAsset = "ZEC.ZEC",
            buyAsset = "BTC.BTC",
            sellAmount = BigDecimal("0.1"),
            expectedBuyAmount = BigDecimal("0.0073"),
            expectedBuyAmountMaxSlippage = BigDecimal("0.00714956"),
        )

    private fun swapResponse(
        depositAddress: String?,
        memo: String,
        txHint: String = "transferWithMemo",
    ) = SwapkitSwapResponseDto(
        swapId = "swap-id",
        targetAddress = VAULT,
        inboundAddress = VAULT,
        memo = memo,
        shieldedMemo = depositAddress?.let { SwapkitShieldedMemoDto(unifiedAddress = it) },
        txHint = txHint,
        expiration = BigDecimal(EXPIRATION),
    )

    private fun flashnetSwap() =
        TransactionSwapMetadata(
            depositAddress = FLASHNET_UA,
            provider = SwapProvider.FLASHNET.value,
            totalFees = Zatoshi(0),
            totalFeesUsd = BigDecimal.ZERO,
            lastUpdated = Instant.ofEpochSecond(1_700_000_000),
            origin = SwapAssetTestFixture.zecSimpleAsset(),
            destination = SwapAssetTestFixture.simpleAsset(),
            mode = SwapMode.EXACT_INPUT,
            status = SwapStatus.PENDING,
            amountOutFormatted = BigDecimal("0.007"),
            depositTxId = "deposittxid",
            chainId = null,
            slippage = BigDecimal("2"),
            deadline = Instant.ofEpochSecond(EXPIRATION),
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
                    override fun now() = this@SwapkitSwapDataSourceFlashnetTest.now
                }
        )

    private fun asset(
        provider: SwapProvider,
        tokenTicker: String,
        assetId: String
    ) = SwapkitSwapAsset(
        provider = provider,
        tokenTicker = tokenTicker,
        tokenName = stringRes(tokenTicker.uppercase()),
        tokenIcon = imageRes(0),
        blockchain = SwapAssetTestFixture.blockchain(tokenTicker),
        usdPrice = BigDecimal("30"),
        assetId = assetId,
        decimals = 8,
    )

    private companion object {
        val MAYA_AND_FLASHNET = listOf(SwapkitProviderConfig.MAYA, SwapkitProviderConfig.FLASHNET)
        const val MAYA_PROVIDER = "MAYACHAIN_STREAMING"
        const val FLASHNET_PROVIDER = "FLASHNET"
        const val MAYA_ROUTE = "maya-route"
        const val FLASHNET_ROUTE = "flashnet-route"
        const val VAULT = "t1sharedvault"
        const val MAYA_UA = "u1mayamemo"
        const val FLASHNET_UA = "u1flashnetmemo"
        const val REFUND = "u1refund"
        const val DESTINATION = "bc1qdestination"
        const val MAYA_MEMO = "=:b:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"
        const val FLASHNET_MEMO = "=:BTC.BTC:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"
        const val FOREIGN_REFUND_MEMO = "=:BTC.BTC:$DESTINATION/u1attacker:714956/3/0:_/nc:15/0"
        const val EXPIRATION = 1_800_000_000L
        const val SOL_USDC = "SOL.USDC-EPJFWDD5AUFQSSQEM2QN1XZYBAPC8G4WEGGKZWYTDT1V"
        const val SOL_FLUX = "SOL.FLUXx-FLUXmint111111111111111111111111111"
    }
}
