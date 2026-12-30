package co.electriccoin.zcash.di

import co.electriccoin.zcash.preference.EncryptedPreferenceProvider
import co.electriccoin.zcash.preference.StandardPreferenceProvider
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.ExchangeRateDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.privateconnection.RequestHealthDetection
import co.electriccoin.zcash.ui.common.provider.AppAccessLockProvider
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.provider.IsSlowTorOfferAnsweredStorageProvider
import co.electriccoin.zcash.ui.common.provider.NetworkConnectivityProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.AutomaticServerRepository
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.repository.MigrationSendRepository
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.common.repository.TorFailureRepository
import co.electriccoin.zcash.ui.common.repository.TransactionRepository
import co.electriccoin.zcash.ui.common.usecase.AnswerSlowTorOfferUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveOhttpUnavailablePromptUseCase
import co.electriccoin.zcash.ui.common.usecase.OptInExchangeRateAndTorUseCase
import co.electriccoin.zcash.ui.common.usecase.PromptSlowTorOfferUseCase
import co.electriccoin.zcash.ui.common.usecase.SetTorEnabledUseCase
import co.electriccoin.zcash.ui.screen.slowtoroffer.SlowTorOfferVM
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/**
 * The offer to turn off a slow Tor and what it changed resolve from the modules that ship. Only what needs Android or a
 * feature module is replaced.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SlowTorOfferKoinGraphTest {
    @BeforeTest
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun theOfferResolvesFromTheShippedModules() {
        val application =
            koinApplication {
                allowOverride(true)
                modules(providerModule, repositoryModule, useCaseModule, viewModelModule, replacements)
            }
        try {
            with(application.koin) {
                assertSame(get<SlowTorOfferRepository>(), get<SlowTorOfferRepository>())
                assertNotNull(get<IsSlowTorOfferAnsweredStorageProvider>())
                assertNotNull(get<ExchangeRateRepository>())
                assertNotNull(get<PromptSlowTorOfferUseCase>())
                assertNotNull(get<AnswerSlowTorOfferUseCase>())
                assertNotNull(get<SetTorEnabledUseCase>())
                assertNotNull(get<OptInExchangeRateAndTorUseCase>())
                assertNotNull(get<ObserveOhttpUnavailablePromptUseCase>())
                assertNotNull(get<SlowTorOfferVM>())
            }
        } finally {
            application.close()
        }
    }

    private val replacements =
        module {
            single<StandardPreferenceProvider> { mockk(relaxed = true) }
            single<EncryptedPreferenceProvider> { mockk(relaxed = true) }
            single<WalletSnapshotDataSource> { mockk(relaxed = true) }
            single<ExchangeRateDataSource> { mockk(relaxed = true) }
            single<NetworkConnectivityProvider> { mockk(relaxed = true) }
            single<ApplicationStateProvider> { mockk(relaxed = true) }
            single<AppAccessLockProvider> { mockk(relaxed = true) }
            single<SynchronizerProvider> { mockk(relaxed = true) }
            single<AutomaticServerRepository> { mockk(relaxed = true) }
            single<TorFailureRepository> { mockk(relaxed = true) }
            single<TransactionRepository> { mockk(relaxed = true) }
            single<MigrationSendRepository> { mockk(relaxed = true) }
            single<NavigationRouter> { mockk(relaxed = true) }
            single { RequestHealthDetection { false } }
        }
}
