package co.electriccoin.zcash.ui.screen.swap.picker

import android.content.Context
import co.electriccoin.zcash.di.useCaseModule
import co.electriccoin.zcash.di.viewModelModule
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.provider.SimpleSwapAssetProvider
import co.electriccoin.zcash.ui.common.repository.SwapAssetsData
import co.electriccoin.zcash.ui.common.repository.SwapRepository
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
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/**
 * The address-book blockchain picker lists the chains NEAR serves, as before SwapKit was added: it reads and loads
 * NEAR's catalog only, so opening it never contacts SwapKit through the aggregated repository.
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
        val koin =
            koinApplication {
                allowOverride(true)
                modules(
                    viewModelModule,
                    useCaseModule,
                    module {
                        single<SwapRepository> { aggregator }
                        single<SwapRepository>(named(SwapProvider.NEAR)) { near }
                        single<SimpleSwapAssetProvider> { mockk(relaxed = true) }
                        single<NavigationRouter> { mockk(relaxed = true) }
                        single<Context> { mockk(relaxed = true) }
                    }
                )
            }.koin

        val vm = koin.get<SwapBlockchainPickerVM> { parametersOf(SwapBlockchainPickerArgs()) }
        vm.state.value

        coVerify(exactly = 1) { near.requestRefreshAssetsOnce() }
        verify(atLeast = 1) { near.assets }
        coVerify(exactly = 0) { aggregator.requestRefreshAssetsOnce() }
        verify(exactly = 0) { aggregator.assets }
    }

    private fun repository(): SwapRepository =
        mockk(relaxed = true) { every { assets } returns MutableStateFlow(SwapAssetsData()) }
}
