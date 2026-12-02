package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.ZcashShieldedSwapAddress
import co.electriccoin.zcash.ui.common.model.ZcashTransparentSwapAddress
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitQuoteResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitRouteDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitShieldedMemoDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapQuote
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTokenDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTokensResponseDto
import co.electriccoin.zcash.ui.common.provider.BlockchainProvider
import co.electriccoin.zcash.ui.common.provider.SwapkitApiProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.provider.TokenIconProvider
import co.electriccoin.zcash.ui.common.provider.TokenNameProvider
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.time.Clock
import kotlin.time.toKotlinInstant

/**
 * The deposit targets [SwapkitSwapDataSource] offers a Maya quote with: the value to the transparent vault of
 * `inboundAddress`, a zero-valued memo note to the unified address of `shieldedMemo`, and the memo it carries.
 * Anything missing or of the wrong address type fails closed, so no deposit is offered that Maya would ignore.
 */
class SwapkitSwapDataSourceDepositTest {
    private val swapkitApiProvider = mockk<SwapkitApiProvider>()
    private val walletSynchronizer =
        mockk<Synchronizer> {
            coEvery { validateAddress(any()) } returns AddressType.Unified
            coEvery { validateAddress(MAYA_VAULT) } returns AddressType.Transparent
        }
    private val synchronizerProvider =
        mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns walletSynchronizer }
    private val now: kotlin.time.Instant = Instant.ofEpochSecond(1_700_000_000).toKotlinInstant()
    private val dataSource =
        SwapkitSwapDataSource(
            configs = listOf(SwapkitProviderConfig.MAYA),
            swapkitApiProvider = swapkitApiProvider,
            tokenIconProvider = mockk<TokenIconProvider>(relaxed = true),
            tokenNameProvider = mockk<TokenNameProvider>(relaxed = true),
            blockchainProvider = mockk<BlockchainProvider>(relaxed = true),
            addressResolver = SwapAddressResolver(synchronizerProvider),
            clock =
                object : Clock {
                    override fun now() = this@SwapkitSwapDataSourceDepositTest.now
                }
        )

    private val zec = mayaAsset(tokenTicker = "zec", assetId = "ZEC.ZEC")
    private val btc = mayaAsset(tokenTicker = "btc", assetId = "BTC.BTC")

    @Test
    fun theDepositPaysMayasVaultWithAMemoNoteToMayasUnifiedAddress() =
        runBlocking<Unit> {
            givenQuote()

            val quote = assertIs<SwapkitSwapQuote>(requestQuote())

            assertEquals(SwapProvider.MAYA, quote.provider)
            assertIs<ZcashTransparentSwapAddress>(quote.depositAddress)
            assertEquals(MAYA_VAULT, quote.depositAddress.address)
            assertIs<ZcashShieldedSwapAddress>(quote.depositMemoAddress)
            assertEquals(MAYA_UA, quote.depositMemoAddress.address)
            assertEquals(MEMO, quote.depositMemo)
            assertEquals("swap-id", quote.swapId)
            assertEquals("zcash", quote.trackingChainId)
            assertEquals(SwapMode.EXACT_INPUT, quote.mode)
            assertEquals(BigDecimal("10000000"), quote.amountIn)
            assertEquals(Instant.ofEpochSecond(EXPIRATION).toKotlinInstant(), quote.deadline)
            assertEquals(REFUND, quote.refundAddress.address)
            assertEquals(DESTINATION, quote.destinationAddress.address)
        }

    /** Maya ignores a deposit without its vault output, so a swap naming no `inboundAddress` is never offered. */
    @Test
    fun aQuoteWithoutAnInboundVaultIsUnusable() =
        runBlocking<Unit> {
            givenQuote(swap = swapResponse(inboundAddress = null))
            assertFailsWith<SwapQuoteUnusableException> { requestQuote() }
            givenQuote(swap = swapResponse(inboundAddress = " "))
            assertFailsWith<SwapQuoteUnusableException> { requestQuote() }
        }

    /** The vault the value is paid to must be a plain transparent address: neither unified nor TEX. */
    @Test
    fun anInboundVaultThatIsNotTransparentIsUnusable() =
        runBlocking<Unit> {
            givenQuote()
            coEvery { walletSynchronizer.validateAddress(MAYA_VAULT) } returns AddressType.Unified
            assertFailsWith<SwapQuoteUnusableException> { requestQuote() }
            coEvery { walletSynchronizer.validateAddress(MAYA_VAULT) } returns AddressType.Tex
            assertFailsWith<SwapQuoteUnusableException> { requestQuote() }
        }

    @Test
    fun aQuoteWithoutAShieldedMemoNoteAddressIsUnusable() =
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
    fun aMemoNoteAddressThatIsNotUnifiedIsUnusable() =
        runBlocking<Unit> {
            coEvery { walletSynchronizer.validateAddress(MAYA_UA) } returns AddressType.Transparent
            givenQuote()
            assertFailsWith<SwapQuoteUnusableException> { requestQuote() }
        }

    /** The `/v3/swap` expiration is read as seconds, or as milliseconds above 1e12: both name the same deadline. */
    @Test
    fun theDeadlineIsReadFromSecondsAndFromMilliseconds() =
        runBlocking<Unit> {
            val deadline = Instant.ofEpochSecond(DEADLINE_SECONDS).toKotlinInstant()

            givenQuote(swap = swapResponse().copy(expiration = BigDecimal(DEADLINE_SECONDS)))
            assertEquals(deadline, requestQuote().deadline)

            givenQuote(swap = swapResponse().copy(expiration = BigDecimal(DEADLINE_SECONDS * 1000)))
            assertEquals(deadline, requestQuote().deadline)
        }

    private suspend fun requestQuote() =
        dataSource
            .requestQuotes(
                amount = BigDecimal("0.1"),
                refundAddress = REFUND,
                destinationAddress = DESTINATION,
                pairs = mapOf(SwapProvider.MAYA to SwapkitQuotePair(originAsset = zec, destinationAsset = btc)),
                slippage = BigDecimal("2"),
            ).getValue(SwapProvider.MAYA)
            .getOrThrow()

    private fun givenQuote(swap: SwapkitSwapResponseDto = swapResponse()) {
        coEvery { swapkitApiProvider.requestQuote(any()) } returns SwapkitQuoteResponseDto(routes = listOf(route()))
        coEvery { swapkitApiProvider.buildSwap(any()) } returns swap
        coEvery { swapkitApiProvider.getSupportedTokens("MAYACHAIN") } returns
            SwapkitTokensResponseDto(
                tokens =
                    listOf("ZEC.ZEC", "BTC.BTC").map { identifier ->
                        SwapkitTokenDto(chain = identifier.substringBefore('.'), identifier = identifier, decimals = 8)
                    }
            )
    }

    private fun route() =
        SwapkitRouteDto(
            routeId = "route-id",
            providers = listOf("MAYACHAIN_STREAMING"),
            sellAsset = "ZEC.ZEC",
            buyAsset = "BTC.BTC",
            sellAmount = BigDecimal("0.1"),
            expectedBuyAmount = BigDecimal("0.00724"),
            expectedBuyAmountMaxSlippage = BigDecimal("0.00714956"),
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

private const val MAYA_VAULT = "t1mayavault"

private const val MAYA_UA = "u1mayamemo"

private const val REFUND = "u1refund"

private const val DESTINATION = "bc1qdestination"

private const val MEMO = "=:b:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"

private const val EXPIRATION = 1_800_000_000L

private const val DEADLINE_SECONDS = 1_800_000_500L

private const val MAX_MEMO_BYTES = 512
