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
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitQuoteResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitRouteDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitShieldedMemoDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapQuote
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackResponseDto
import co.electriccoin.zcash.ui.common.provider.BlockchainProvider
import co.electriccoin.zcash.ui.common.provider.ResponseWithSwapkitErrorException
import co.electriccoin.zcash.ui.common.provider.SwapkitApiProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.provider.TokenIconProvider
import co.electriccoin.zcash.ui.common.provider.TokenNameProvider
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.time.toKotlinInstant

/**
 * [SwapkitSwapDataSource] turns a SwapKit Maya quote into a shielded memo deposit to Maya's unified address, and
 * fails closed on anything it cannot verify.
 */
class SwapkitSwapDataSourceTest {
    private val swapkitApiProvider = mockk<SwapkitApiProvider>()
    private val walletSynchronizer =
        mockk<Synchronizer> { coEvery { validateAddress(any()) } returns AddressType.Unified }
    private val synchronizerProvider =
        mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns walletSynchronizer }
    private val dataSource =
        SwapkitSwapDataSource(
            config = SwapkitProviderConfig.MAYA,
            swapkitApiProvider = swapkitApiProvider,
            tokenIconProvider = mockk<TokenIconProvider>(relaxed = true),
            tokenNameProvider = mockk<TokenNameProvider>(relaxed = true),
            blockchainProvider = mockk<BlockchainProvider>(relaxed = true),
            addressResolver = SwapAddressResolver(synchronizerProvider)
        )

    private val zec = mayaAsset(tokenTicker = "zec", assetId = "ZEC.ZEC")
    private val btc = mayaAsset(tokenTicker = "btc", assetId = "BTC.BTC")

    @Test
    fun theDepositIsAShieldedMemoSendToMayasUnifiedAddress() =
        runBlocking<Unit> {
            givenQuote()

            val quote = assertIs<SwapkitSwapQuote>(requestQuote())

            assertEquals(SwapProvider.MAYA, quote.provider)
            assertEquals(MAYA_UA, quote.depositAddress.address)
            assertEquals(MEMO, quote.depositMemo)
            assertEquals("swap-id", quote.swapId)
            assertEquals("zcash", quote.trackingChainId)
            assertEquals(SwapMode.EXACT_INPUT, quote.mode)
            assertEquals(BigDecimal("10000000"), quote.amountIn)
            assertEquals(Instant.ofEpochSecond(EXPIRATION).toKotlinInstant(), quote.deadline)
            assertEquals(REFUND, quote.refundAddress.address)
            assertEquals(DESTINATION, quote.destinationAddress.address)
        }

    /** Every itemised fee is priced in USD; the affiliate share is reported apart and never charged on input. */
    @Test
    fun feesArePricedFromTheItemisedFees() =
        runBlocking<Unit> {
            givenQuote()

            val quote = assertIs<SwapkitSwapQuote>(requestQuote())

            assertEquals(0, BigDecimal("1.118").compareTo(quote.providerFeesUsd))
            assertEquals(0, BigDecimal("0.1").compareTo(quote.affiliateFeeUsd))
            assertEquals(0, BigDecimal("1.118").compareTo(quote.getTotalFeesUsd(null)))
            assertEquals(0, BigDecimal("0.1").compareTo(quote.getTotal(null)))
        }

    @Test
    fun aQuoteWithoutAShieldedDepositAddressIsUnusable() =
        runBlocking<Unit> {
            givenQuote(swap = swapResponse(shieldedMemo = null))
            assertFailsWith<SwapQuoteUnusableException> { requestQuote() }
        }

    @Test
    fun aQuoteWithAnotherDepositHintIsUnusable() =
        runBlocking<Unit> {
            givenQuote(swap = swapResponse(txHint = "transfer"))
            assertFailsWith<SwapQuoteUnusableException> { requestQuote() }
        }

    @Test
    fun aQuoteWithoutAMemoIsUnusable() =
        runBlocking<Unit> {
            givenQuote(swap = swapResponse(memo = " "))
            assertFailsWith<SwapQuoteUnusableException> { requestQuote() }
        }

    @Test
    fun aMemoLongerThanAShieldedMemoIsUnusable() =
        runBlocking<Unit> {
            givenQuote(swap = swapResponse(memo = MEMO + "x".repeat(MAX_MEMO_BYTES)))
            assertFailsWith<SwapQuoteUnusableException> { requestQuote() }
        }

    @Test
    fun aDepositAddressThatIsNotUnifiedIsUnusable() =
        runBlocking<Unit> {
            coEvery { walletSynchronizer.validateAddress(MAYA_UA) } returns AddressType.Transparent
            givenQuote()
            assertFailsWith<SwapQuoteUnusableException> { requestQuote() }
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
        }

    @Test
    fun mayaNeverQuotesASwapIntoZec() =
        runBlocking<Unit> {
            assertFailsWith<IllegalArgumentException> {
                dataSource.requestQuote(
                    swapMode = SwapMode.FLEX_INPUT,
                    amount = BigDecimal("0.1"),
                    refundAddress = "bc1qrefund",
                    originAsset = btc,
                    destinationAddress = REFUND,
                    destinationAsset = zec,
                    slippage = BigDecimal("2"),
                    affiliateAddress = "affiliate"
                )
            }
            coVerify(exactly = 0) { swapkitApiProvider.requestQuote(any()) }
        }

    /** `/track` is keyed by the deposit transaction; slippage, deadline and fee come from the saved swap. */
    @Test
    fun theStatusIsTrackedByTheDepositTransaction() =
        runBlocking<Unit> {
            val trackRequest = SwapkitTrackRequestDto(hash = "deposittxid", chainId = "zcash")
            coEvery { swapkitApiProvider.track(trackRequest) } returns
                SwapkitTrackResponseDto(
                    status = "swapping",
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

    private suspend fun requestQuote() =
        dataSource.requestQuote(
            swapMode = SwapMode.EXACT_INPUT,
            amount = BigDecimal("0.1"),
            refundAddress = REFUND,
            originAsset = zec,
            destinationAddress = DESTINATION,
            destinationAsset = btc,
            slippage = BigDecimal("2"),
            affiliateAddress = "affiliate"
        )

    private fun givenQuote(
        routes: List<SwapkitRouteDto> = listOf(route()),
        swap: SwapkitSwapResponseDto = swapResponse(),
    ) {
        coEvery { swapkitApiProvider.requestQuote(any()) } returns SwapkitQuoteResponseDto(routes = routes)
        coEvery { swapkitApiProvider.buildSwap(any()) } returns swap
    }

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
        shieldedMemo: SwapkitShieldedMemoDto? = SwapkitShieldedMemoDto(unifiedAddress = MAYA_UA, uivk = "uivk"),
        txHint: String = "transferWithMemo",
        memo: String = MEMO,
    ) = SwapkitSwapResponseDto(
        swapId = "swap-id",
        targetAddress = "t1sharedvault",
        memo = memo,
        shieldedMemo = shieldedMemo,
        txHint = txHint,
        expiration = BigDecimal(EXPIRATION),
    )

    private fun swapkitError(code: String): ResponseWithSwapkitErrorException =
        mockk { every { error } returns SwapkitErrorDto(error = code) }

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
        const val MAYA_UA = "u1mayavault"
        const val REFUND = "u1refund"
        const val DESTINATION = "bc1qdestination"
        const val MEMO = "=:b:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"
        const val EXPIRATION = 1_800_000_000L
        const val MAX_MEMO_BYTES = 512
    }
}
