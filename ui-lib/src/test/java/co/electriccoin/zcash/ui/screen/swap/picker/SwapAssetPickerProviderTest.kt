package co.electriccoin.zcash.ui.screen.swap.picker

import android.content.Context
import android.content.res.Configuration
import co.electriccoin.zcash.di.useCaseModule
import co.electriccoin.zcash.di.viewModelModule
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.SwapkitTestFixture
import co.electriccoin.zcash.ui.common.model.CompositeSwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.provider.SimpleSwapAssetProvider
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SwapAssetsData
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.koin.core.parameter.parametersOf
import org.koin.core.qualifier.named
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * iOS `swapkitOnlyAssetsHiddenForSwapIntoZec`: the asset picker a swap into ZEC opens (provider NEAR) lists NEAR's
 * assets alone, so an asset only Maya serves is never offered, not even by a search that matches it; the picker a
 * swap from ZEC opens (no provider) lists every provider's assets.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapAssetPickerProviderTest {
    private val nearBtc = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")
    private val mayaBtc = SwapkitTestFixture.swapkitAsset(tokenTicker = "btc", assetId = "BTC.BTC")
    private val mayaDash = SwapkitTestFixture.swapkitAsset(tokenTicker = "dash", assetId = "DASH.DASH")

    private val near = repository(SwapAssetsData(data = listOf(nearBtc)))
    private val aggregator =
        repository(SwapAssetsData(data = listOf(CompositeSwapAsset(listOf(nearBtc, mayaBtc)), mayaDash)))

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun theNearPickerListsNoMayaOnlyAsset() =
        runTest {
            val vm = picker(SwapProvider.NEAR)

            assertEquals(listOf("btc"), tickersOf(vm))
        }

    @Test
    fun aSearchInTheNearPickerFindsNoMayaOnlyAsset() =
        runTest {
            val vm = picker(SwapProvider.NEAR)

            checkNotNull(vm.state.value).search.onValueChange("da")

            assertEquals(emptyList(), tickersOf(vm))
        }

    @Test
    fun thePickerOverEveryProviderListsTheMayaOnlyAsset() =
        runTest {
            val vm = picker(provider = null)

            assertEquals(listOf("btc", "dash"), tickersOf(vm))

            checkNotNull(vm.state.value).search.onValueChange("da")

            assertEquals(listOf("dash"), tickersOf(vm))
        }

    private fun TestScope.picker(provider: SwapProvider?): SwapAssetPickerVM {
        val koin =
            koinApplication {
                allowOverride(true)
                modules(
                    viewModelModule,
                    useCaseModule,
                    module {
                        single<SwapRepository> { aggregator }
                        single<SwapRepository>(named(SwapProvider.NEAR)) { near }
                        single<SimpleSwapAssetProvider> {
                            mockk(relaxed = true) {
                                every { getCuratedSwapAssets() } returns
                                    listOf(
                                        SwapAssetTestFixture.simpleAsset(tokenTicker = "btc", chainTicker = "btc"),
                                        SwapAssetTestFixture.simpleAsset(tokenTicker = "dash", chainTicker = "dash"),
                                    )
                            }
                        }
                        single<MetadataRepository> {
                            mockk(relaxed = true) { every { observeLastUsedAssetHistory() } returns flowOf(null) }
                        }
                        single<NavigationRouter> { mockk(relaxed = true) }
                        single<Context> { englishContext() }
                    }
                )
            }.koin
        val vm =
            koin.get<SwapAssetPickerVM> {
                parametersOf(SwapAssetPickerArgs(onlyChainTicker = null, provider = provider))
            }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return vm
    }

    /** A context whose configuration names a locale, which token and chain names are resolved in. */
    @Suppress("DEPRECATION")
    private fun englishContext(): Context {
        val configuration = Configuration().apply { locale = Locale.US }
        return mockk(relaxed = true) { every { resources.configuration } returns configuration }
    }

    private fun tickersOf(vm: SwapAssetPickerVM): List<String> =
        assertIs<SwapAssetPickerDataState.Success>(vm.state.value?.data).items.map {
            it.key.toString().split("_")[1]
        }

    private fun repository(assets: SwapAssetsData): SwapRepository =
        mockk(relaxed = true) { every { this@mockk.assets } returns MutableStateFlow(assets) }
}
