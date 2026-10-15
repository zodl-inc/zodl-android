package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.ui.common.datasource.SwapkitSwapDataSource
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test

/**
 * The SwapKit catalogs refresh every [SWAPKIT_ASSET_REFRESH_INTERVAL] instead of NEAR's 30 s, so the shared SwapKit
 * key is not asked for prices twice a minute per install.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapkitAssetRefreshCadenceTest {
    private val dataSource =
        mockk<SwapkitSwapDataSource> {
            every { providers } returns listOf(SwapProvider.MAYA)
            coEvery { getSupportedTokens(SwapProvider.MAYA) } returns
                listOf(asset("zec", "ZEC.ZEC"), asset("btc", "BTC.BTC"))
        }

    @Test
    fun aSwapkitCatalogRefreshesEveryMinute() =
        runTest {
            val repository =
                SwapkitSwapRepositoryImpl(
                    swapDataSource = dataSource,
                    swapAssetCacheProviders = mapOf(SwapProvider.MAYA to mockk(relaxed = true)),
                    scope = backgroundScope
                )

            repository.requestRefreshAssets()
            runCurrent()
            coVerify(exactly = 1) { dataSource.getSupportedTokens(SwapProvider.MAYA) }

            advanceTimeBy(30_000)
            runCurrent()
            coVerify(exactly = 1) { dataSource.getSupportedTokens(SwapProvider.MAYA) }

            advanceTimeBy(30_000)
            runCurrent()
            coVerify(exactly = 2) { dataSource.getSupportedTokens(SwapProvider.MAYA) }

            advanceTimeBy(10 * 60_000)
            runCurrent()
            coVerify(exactly = 12) { dataSource.getSupportedTokens(SwapProvider.MAYA) }
            repository.clear()
        }

    private fun asset(tokenTicker: String, assetId: String) =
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
