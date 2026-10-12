package co.electriccoin.zcash.di

import android.app.Application
import android.content.Context
import co.electriccoin.zcash.gift.di.featureGiftModule
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.gift.GiftAppHooks
import co.electriccoin.zcash.ui.common.gift.GiftNavContributor
import co.electriccoin.zcash.ui.common.gift.GiftNavigator
import co.electriccoin.zcash.ui.common.gift.GiftResources
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.PersistableWalletProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.usecase.ClearClipboardUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.ReadClipboardTextUseCase
import co.electriccoin.zcash.ui.screen.redeemgift.RedeemGiftArgs
import co.electriccoin.zcash.ui.screen.redeemgift.RedeemGiftVM
import co.electriccoin.zcash.ui.screen.redeemgift.ScanGiftCardArgs
import co.electriccoin.zcash.ui.screen.redeemgift.ScanGiftCardVM
import co.electriccoin.zcash.ui.screen.redeemgift.paste.PasteGiftCardLinkVM
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Smoke-tests that every gift card ViewModel and every implementation of ui-lib's gift contracts can be resolved
 * through [featureGiftModule] without a [org.koin.core.error.NoDefinitionFoundException], which would otherwise only
 * surface on-device when a gift screen opens. Modelled on VotingKoinGraphSmokeTest (feature-voting).
 *
 * The stubs module provides mockk instances only for types other modules own (ui-lib's providers, data sources and
 * use cases, the app's Context); types featureGiftModule itself must provide are deliberately not stubbed, so a missing
 * registration fails here. The Main dispatcher is a test dispatcher that is never advanced, so the view models'
 * eagerly started collections never run.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GiftKoinGraphSmokeTest {
    private lateinit var koin: KoinApplication

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())

        val stubsModule =
            module {
                single<Context> { mockk(relaxed = true) }
                single<Application> { mockk(relaxed = true) }
                single<NavigationRouter> { mockk(relaxed = true) }

                single<AccountDataSource> { mockk(relaxed = true) }
                single<SynchronizerProvider> { mockk(relaxed = true) }
                single<PersistableWalletProvider> { mockk(relaxed = true) }
                single<IsTorEnabledStorageProvider> { mockk(relaxed = true) }

                factory { mockk<GetSelectedWalletAccountUseCase>(relaxed = true) }
                factory { mockk<ReadClipboardTextUseCase>(relaxed = true) }
                factory { mockk<ClearClipboardUseCase>(relaxed = true) }

                factory { ScanGiftCardArgs() }
                factory { RedeemGiftArgs(linkId = "link-1") }
            }

        koin =
            koinApplication {
                modules(featureGiftModule, stubsModule)
            }
    }

    @AfterTest
    fun tearDown() {
        koin.close()
        Dispatchers.resetMain()
    }

    @Test
    fun scanGiftCardVM_resolvesFromKoin() {
        koin.koin.get<ScanGiftCardVM>()
    }

    @Test
    fun pasteGiftCardLinkVM_resolvesFromKoin() {
        koin.koin.get<PasteGiftCardLinkVM>()
    }

    @Test
    fun redeemGiftVM_resolvesFromKoin() {
        koin.koin.get<RedeemGiftVM>()
    }

    @Test
    fun giftNavigator_resolvesFromKoin() {
        koin.koin.get<GiftNavigator>()
    }

    @Test
    fun giftAppHooks_resolvesFromKoin() {
        koin.koin.get<GiftAppHooks>()
    }

    @Test
    fun giftResources_resolvesFromKoin() {
        koin.koin.get<GiftResources>()
    }

    @Test
    fun exactlyOneNavContributorIsRegistered() {
        assertEquals(1, koin.koin.getAll<GiftNavContributor>().size)
    }
}
