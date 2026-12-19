package co.electriccoin.zcash.ui.common.datasource

import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitPriceDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTokenDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTokensResponseDto
import co.electriccoin.zcash.ui.common.provider.BlockchainProvider
import co.electriccoin.zcash.ui.common.provider.SwapkitApiProvider
import co.electriccoin.zcash.ui.common.provider.TokenIconProvider
import co.electriccoin.zcash.ui.common.provider.TokenNameProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Every install shares one SwapKit API key, so [SwapkitSwapDataSource.getSupportedTokens] reuses a provider's
 * `/tokens` list for ten minutes and serves the providers refreshing in one cycle from one `/price` batch naming
 * all their offered identifiers.
 */
class SwapkitSwapDataSourcePriceBatchTest {
    private val swapkitApiProvider =
        mockk<SwapkitApiProvider> {
            coEvery { getSupportedTokens("MAYACHAIN") } returns tokens("ZEC.ZEC", "BTC.BTC")
            coEvery { getSupportedTokens("FLASHNET") } returns tokens("ZEC.ZEC", "SOL.SOL")
            coEvery { getPrices(any()) } answers {
                firstArg<List<String>>().map { SwapkitPriceDto(identifier = it, priceUsd = BigDecimal.TEN) }
            }
        }
    private var now = Instant.fromEpochSeconds(1_700_000_000)
    private val dataSource =
        SwapkitSwapDataSource(
            configs = listOf(SwapkitProviderConfig.MAYA, SwapkitProviderConfig.FLASHNET),
            swapkitApiProvider = swapkitApiProvider,
            tokenIconProvider = mockk<TokenIconProvider>(relaxed = true),
            tokenNameProvider = mockk<TokenNameProvider>(relaxed = true),
            blockchainProvider = mockk<BlockchainProvider>(relaxed = true),
            addressResolver = mockk(relaxed = true),
            clock =
                object : Clock {
                    override fun now() = this@SwapkitSwapDataSourcePriceBatchTest.now
                }
        )

    /** A provider's token list is reused for ten minutes while its prices are asked again every cycle. */
    @Test
    fun theTokenListIsReusedForTenMinutes() =
        runBlocking<Unit> {
            dataSource.getSupportedTokens(SwapProvider.MAYA)
            now += 1.minutes
            dataSource.getSupportedTokens(SwapProvider.MAYA)
            now += 9.minutes - 1.seconds
            dataSource.getSupportedTokens(SwapProvider.MAYA)

            coVerify(exactly = 1) { swapkitApiProvider.getSupportedTokens("MAYACHAIN") }
            coVerify(exactly = 3) { swapkitApiProvider.getPrices(any()) }

            now += 1.seconds
            dataSource.getSupportedTokens(SwapProvider.MAYA)

            coVerify(exactly = 2) { swapkitApiProvider.getSupportedTokens("MAYACHAIN") }
        }

    /**
     * Once both lists loaded, the first provider of a cycle asks `/price` for both providers' identifiers and the
     * second is priced from that batch, so a cycle costs one `/price` call.
     */
    @Test
    fun theProvidersOfOneCycleShareOnePriceCall() =
        runBlocking<Unit> {
            dataSource.getSupportedTokens(SwapProvider.MAYA)
            dataSource.getSupportedTokens(SwapProvider.FLASHNET)
            coVerify(exactly = 2) { swapkitApiProvider.getPrices(any()) }

            now += 1.minutes
            val maya = dataSource.getSupportedTokens(SwapProvider.MAYA)
            val flashnet = dataSource.getSupportedTokens(SwapProvider.FLASHNET)

            coVerify(exactly = 3) { swapkitApiProvider.getPrices(any()) }
            coVerify(exactly = 1) { swapkitApiProvider.getPrices(listOf("ZEC.ZEC", "BTC.BTC", "SOL.SOL")) }
            assertEquals(listOf(BigDecimal.TEN, BigDecimal.TEN), maya.map { it.usdPrice })
            assertEquals(listOf(BigDecimal.TEN, BigDecimal.TEN), flashnet.map { it.usdPrice })
        }

    /**
     * A batch that did not name every identifier a provider asks for is not reused, however young: Flashnet's
     * `SOL.SOL` was not in the batch Maya asked for, so a new call names both lists, and that batch then serves
     * Maya without another call.
     */
    @Test
    fun aPriceBatchMissingARequestedIdentifierIsNotReused() =
        runBlocking<Unit> {
            val batches = mutableListOf<List<String>>()
            coEvery { swapkitApiProvider.getPrices(capture(batches)) } answers {
                firstArg<List<String>>().map { SwapkitPriceDto(identifier = it, priceUsd = BigDecimal.TEN) }
            }

            dataSource.getSupportedTokens(SwapProvider.MAYA)
            assertEquals(1, batches.size)

            now += 5.seconds
            val flashnet = dataSource.getSupportedTokens(SwapProvider.FLASHNET)
            assertEquals(2, batches.size)
            assertEquals(setOf("ZEC.ZEC", "BTC.BTC", "SOL.SOL"), batches[1].toSet())
            assertEquals(listOf(BigDecimal.TEN, BigDecimal.TEN), flashnet.map { it.usdPrice })

            now += 5.seconds
            dataSource.getSupportedTokens(SwapProvider.MAYA)
            assertEquals(2, batches.size)
        }

    /** A failed `/price` call is not reused: the next refresh asks again at once. */
    @Test
    fun aFailedPriceCallIsNotReused() =
        runBlocking<Unit> {
            coEvery { swapkitApiProvider.getPrices(any()) } throws IllegalStateException("offline")
            runCatching { dataSource.getSupportedTokens(SwapProvider.MAYA) }
            coEvery { swapkitApiProvider.getPrices(any()) } returns emptyList()

            dataSource.getSupportedTokens(SwapProvider.MAYA)

            coVerify(exactly = 2) { swapkitApiProvider.getPrices(any()) }
            coVerify(exactly = 1) { swapkitApiProvider.getSupportedTokens("MAYACHAIN") }
        }

    private fun tokens(vararg identifiers: String) =
        SwapkitTokensResponseDto(
            tokens =
                identifiers.map { identifier ->
                    SwapkitTokenDto(chain = identifier.substringBefore('.'), identifier = identifier, decimals = 8)
                }
        )
}
