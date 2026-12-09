package co.electriccoin.zcash.di

import android.app.Application
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapAssetsData
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.koin.core.qualifier.named
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The aggregated swap repository quotes SwapKit (Maya) on mainnet only: SwapKit is reached through the OHTTP gateway
 * alias `swapkit.zodl.com`, which has no testnet route, so a testnet build never even creates the SwapKit source.
 */
class SwapSourcesKoinGraphTest {
    private var swapkitSourcesCreated = 0

    @Test
    fun mainnetAggregatesNearAndSwapkit() {
        val aggregator = aggregator(isTestnet = false)

        assertEquals(listOf(SwapProvider.NEAR, SwapProvider.MAYA), aggregator.providers)
        assertEquals(1, swapkitSourcesCreated)
    }

    @Test
    fun testnetAggregatesNearAloneAndNeverCreatesTheSwapkitSource() {
        val aggregator = aggregator(isTestnet = true)

        assertEquals(listOf(SwapProvider.NEAR), aggregator.providers)
        assertEquals(0, swapkitSourcesCreated)
    }

    /**
     * The aggregator of a graph built for the network. The graph is closed afterwards: [repositoryModule] is shared
     * by every test, and a single it created stays cached in it until its graph closes.
     */
    private fun aggregator(isTestnet: Boolean): SwapAggregatorRepository {
        val koinApplication =
            koinApplication {
                allowOverride(true)
                modules(
                    repositoryModule,
                    module {
                        single<Application> {
                            mockk(relaxed = true) { every { resources.getBoolean(any()) } returns isTestnet }
                        }
                        single<SwapRepository>(named(SwapProvider.NEAR)) { source(SwapProvider.NEAR) }
                        single<SwapRepository>(SWAPKIT_SWAP_SOURCE) {
                            swapkitSourcesCreated++
                            source(SwapProvider.MAYA)
                        }
                    }
                )
            }
        return try {
            koinApplication.koin.get()
        } finally {
            koinApplication.close()
        }
    }

    private fun source(provider: SwapProvider): SwapRepository =
        mockk(relaxed = true) {
            every { providers } returns listOf(provider)
            every { assets } returns MutableStateFlow(SwapAssetsData())
        }
}
