package co.electriccoin.zcash.ui.screen.swap.picker

import android.content.Context
import android.content.res.Configuration
import co.electriccoin.zcash.di.useCaseModule
import co.electriccoin.zcash.di.viewModelModule
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.SimpleSwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.common.provider.SimpleSwapAssetProvider
import co.electriccoin.zcash.ui.common.repository.SwapAssetsData
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.koin.core.parameter.parametersOf
import org.koin.core.qualifier.named
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.math.BigDecimal
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * The address-book blockchain picker lists the chains NEAR serves, as before SwapKit was added: it reads and loads
 * NEAR's catalog only, so opening it never contacts SwapKit through the aggregated repository, a chain only Maya
 * serves is never offered, and before NEAR's catalog loads the curated chains stand in.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapBlockchainPickerWiringTest {
    private val near = repository()
    private val aggregator = repository()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun thePickerReadsAndLoadsNearsCatalogOnly() {
        val vm = picker()
        vm.state.value

        coVerify(exactly = 1) { near.requestRefreshAssetsOnce() }
        verify(atLeast = 1) { near.assets }
        coVerify(exactly = 0) { aggregator.requestRefreshAssetsOnce() }
        verify(exactly = 0) { aggregator.assets }
    }

    /** A chain only Maya serves, such as Dash, is never offered for a contact: the picker lists NEAR's chains. */
    @Test
    fun aChainOnlyMayaServesIsNotOffered() {
        every { near.assets } returns MutableStateFlow(SwapAssetsData(data = listOf(nearUsdc)))
        every { aggregator.assets } returns MutableStateFlow(SwapAssetsData(data = listOf(nearUsdc, mayaDash)))

        val curatedWithDash = curated + SwapAssetTestFixture.simpleAsset(tokenTicker = "dash", chainTicker = "dash")

        assertEquals(listOf("eth"), chainsOf(picker(curatedWithDash)))
    }

    /**
     * Before NEAR's catalog has loaded, the picker falls back to the curated chains, even while only Maya's assets
     * are loaded: Maya's chains never stand in for them.
     */
    @Test
    fun onlyMayaAssetsFallBackToTheCuratedChains() {
        every { near.assets } returns MutableStateFlow(SwapAssetsData(isLoading = true))
        every { aggregator.assets } returns MutableStateFlow(SwapAssetsData(data = listOf(mayaDash)))

        assertEquals(listOf("btc", "eth"), chainsOf(picker()))
    }

    private val nearUsdc = SwapAssetTestFixture.asset(tokenTicker = "usdc", chainTicker = "eth")

    private val mayaDash =
        SwapkitSwapAsset(
            provider = SwapProvider.MAYA,
            tokenTicker = "dash",
            tokenName = stringRes("DASH"),
            tokenIcon = imageRes(0),
            blockchain = SwapAssetTestFixture.blockchain("dash"),
            usdPrice = BigDecimal.TEN,
            assetId = "DASH.DASH",
            decimals = 8,
        )

    private val curated =
        listOf(
            SwapAssetTestFixture.simpleAsset(tokenTicker = "usdc", chainTicker = "eth"),
            SwapAssetTestFixture.simpleAsset(tokenTicker = "btc", chainTicker = "btc"),
            SwapAssetTestFixture.zecSimpleAsset(),
        )

    private fun picker(curatedAssets: List<SimpleSwapAsset> = curated): SwapBlockchainPickerVM {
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
                            mockk(relaxed = true) { every { getCuratedSwapAssets() } returns curatedAssets }
                        }
                        single<NavigationRouter> { mockk(relaxed = true) }
                        single<Context> { englishContext() }
                    }
                )
            }.koin
        return koin.get<SwapBlockchainPickerVM> { parametersOf(SwapBlockchainPickerArgs()) }
    }

    /** A context whose configuration names a locale, which chain names are resolved in. */
    @Suppress("DEPRECATION")
    private fun englishContext(): Context {
        val configuration = Configuration().apply { locale = Locale.US }
        return mockk(relaxed = true) { every { resources.configuration } returns configuration }
    }

    private fun chainsOf(vm: SwapBlockchainPickerVM): List<Any?> =
        assertIs<SwapAssetPickerDataState.Success>(vm.state.value.data).items.map { it.key }

    private fun repository(): SwapRepository =
        mockk(relaxed = true) { every { assets } returns MutableStateFlow(SwapAssetsData()) }
}
