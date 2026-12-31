package co.electriccoin.zcash.app

import androidx.lifecycle.ProcessLifecycleOwner
import cash.z.ecc.android.sdk.Synchronizer
import co.electriccoin.zcash.crash.android.GlobalCrashReporter
import co.electriccoin.zcash.crash.android.di.CrashReportersProvider
import co.electriccoin.zcash.crash.android.di.crashProviderModule
import co.electriccoin.zcash.di.addressBookModule
import co.electriccoin.zcash.di.coreModule
import co.electriccoin.zcash.di.dataSourceModule
import co.electriccoin.zcash.di.mapperModule
import co.electriccoin.zcash.di.metadataModule
import co.electriccoin.zcash.di.providerModule
import co.electriccoin.zcash.di.repositoryModule
import co.electriccoin.zcash.di.useCaseModule
import co.electriccoin.zcash.di.viewModelModule
import co.electriccoin.zcash.gift.di.featureGiftModule
import co.electriccoin.zcash.ledger.di.featureLedgerModule
import co.electriccoin.zcash.migration.di.featureMigrationModule
import co.electriccoin.zcash.spackle.StrictModeCompat
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.spackle.process.ProcessNameCompat
import co.electriccoin.zcash.tpqmigration.di.featureTPQMigrationModule
import co.electriccoin.zcash.ui.common.gift.GiftAppHooks
import co.electriccoin.zcash.ui.common.provider.CrashReportingStorageProvider
import co.electriccoin.zcash.ui.common.provider.MigrationNotifier
import co.electriccoin.zcash.ui.common.provider.OhttpBuildConfiguration
import co.electriccoin.zcash.ui.common.provider.OhttpPostQuantumAppConfig
import co.electriccoin.zcash.ui.common.repository.ApplicationStateRepository
import co.electriccoin.zcash.ui.common.repository.AutomaticServerRepository
import co.electriccoin.zcash.ui.common.repository.FlexaRepository
import co.electriccoin.zcash.ui.common.repository.HomeMessageCacheRepository
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.common.repository.TorFailureRepository
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatusRepository
import co.electriccoin.zcash.ui.common.repository.WalletRepository
import co.electriccoin.zcash.ui.common.repository.WalletSnapshotRepository
import co.electriccoin.zcash.ui.common.usecase.EndSwapSessionUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveKeepScreenOnSyncSessionUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveOhttpUnavailablePromptUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveSeedMismatchUseCase
import co.electriccoin.zcash.ui.common.usecase.PromptSlowTorOfferUseCase
import co.electriccoin.zcash.ui.common.usecase.PromptTorFailureUseCase
import co.electriccoin.zcash.ui.common.usecase.RetireTPQHomePromptUseCase
import co.electriccoin.zcash.viewingkey.di.featureViewingKeyModule
import co.electriccoin.zcash.voting.di.featureVotingModule
import com.zodl.appconfig.AppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin
import org.koin.core.parameter.parametersOf
import java.io.File

class ZcashApplication : CoroutineApplication() {
    private val flexaRepository by inject<FlexaRepository>()
    private val getAvailableCrashReporters: CrashReportersProvider by inject()
    private val homeMessageCacheRepository: HomeMessageCacheRepository by inject()
    private val walletSnapshotRepository: WalletSnapshotRepository by inject()
    private val walletConnectionStatusRepository: WalletConnectionStatusRepository by inject()
    private val torFailureRepository: TorFailureRepository by inject()
    private val slowTorOfferRepository: SlowTorOfferRepository by inject()
    private val crashReportingStorageProvider: CrashReportingStorageProvider by inject()
    private val applicationStateRepository: ApplicationStateRepository by inject {
        parametersOf(ProcessLifecycleOwner.get().lifecycle)
    }
    private val walletRepository: WalletRepository by inject()
    private val automaticServerRepository: AutomaticServerRepository by inject()
    private val migrationNotifier: MigrationNotifier by inject()
    private val observeSeedMismatch: ObserveSeedMismatchUseCase by inject()
    private val endSwapSession: EndSwapSessionUseCase by inject()
    private val observeKeepScreenOnSyncSession: ObserveKeepScreenOnSyncSessionUseCase by inject()
    private val giftAppHooks: GiftAppHooks by inject()
    private val observeOhttpUnavailablePrompt: ObserveOhttpUnavailablePromptUseCase by inject()
    private val promptTorFailure: PromptTorFailureUseCase by inject()
    private val promptSlowTorOffer: PromptSlowTorOfferUseCase by inject()
    private val retireTPQHomePrompt: RetireTPQHomePromptUseCase by inject()

    override fun onCreate() {
        super.onCreate()

        configureLogging()

        if (isCrashProcess()) {
            Twig.info { "Skipping app initialization in the crash-reporting process" }
            return
        }

        configureOhttp()

        preloadSdkNativeLibrary()

        configureStrictMode()

        startKoin {
            androidLogger()
            androidContext(this@ZcashApplication)
            modules(
                coreModule,
                providerModule,
                crashProviderModule,
                dataSourceModule,
                repositoryModule,
                addressBookModule,
                metadataModule,
                useCaseModule,
                mapperModule,
                viewModelModule,
                featureMigrationModule,
                featureTPQMigrationModule,
                featureVotingModule,
                featureLedgerModule,
                featureGiftModule,
                featureViewingKeyModule
            )
        }

        // Since analytics will need disk IO internally, we want this to be registered after strict
        // mode is configured to ensure none of that IO happens on the main thread
        configureAnalytics()

        migrationNotifier.createChannel()
        flexaRepository.init()
        homeMessageCacheRepository.init()
        walletSnapshotRepository.init()
        walletConnectionStatusRepository.init()
        torFailureRepository.init()
        slowTorOfferRepository.init()
        applicationStateRepository.init()
        automaticServerRepository.init()
        walletRepository.init()
        applicationScope.launch { observeSeedMismatch() }
        applicationScope.launch { endSwapSession() }
        applicationScope.launch { observeKeepScreenOnSyncSession() }
        applicationScope.launch { giftAppHooks.sweepOrphanedWallets() }
        applicationScope.launch { observeOhttpUnavailablePrompt() }
        applicationScope.launch { promptTorFailure() }
        applicationScope.launch { promptSlowTorOffer() }
        applicationScope.launch { retireTPQHomePrompt() }
    }

    /**
     * Passes this build's OHTTP configuration to the SDK, before anything reads it: the server list, the
     * wallet's endpoint migration and the Synchronizer all depend on which hosts are OHTTP gateways.
     *
     * When the native library is already loaded (via [preloadSdkNativeLibrary]), the SDK installs the configuration
     * natively right away and throws [IllegalArgumentException] on a refused value; otherwise it installs in Kotlin
     * now and natively when the library loads. A refusal at load turns OHTTP off and is logged inside the SDK.
     * The SDK also throws [IllegalStateException] when it read the OHTTP state before the first configure, or when
     * a different configuration is already installed.
     *
     * The app calls this before [preloadSdkNativeLibrary] and before Koin, so OHTTP is installed at cold start
     * without blocking the main thread. The values come from the `app-config` dependency; a network whose
     * values are empty has OHTTP off and behaves as Public only. The post-quantum values come from
     * [OhttpPostQuantumAppConfig] and reach the SDK only with the network's switch on and valid values.
     */
    private fun configureOhttp() {
        OhttpBuildConfiguration.install(
            mainnet =
                OhttpBuildConfiguration.NetworkValues(
                    gatewayHost = AppConfig.Ohttp.GATEWAY_HOST_MAINNET,
                    relayUrl = AppConfig.Ohttp.RELAY_URL_MAINNET,
                    keysDnsName = AppConfig.Ohttp.KEYS_DNS_NAME_MAINNET,
                    signingPublicKey = AppConfig.Ohttp.SIGNING_PUBKEY_MAINNET,
                    relayUrls = AppConfig.Ohttp.RELAY_URLS_MAINNET,
                    relayWeightsPublicKey = AppConfig.Ohttp.RELAY_WEIGHTS_PUBKEY_MAINNET,
                    postQuantum = OhttpPostQuantumAppConfig.mainnet,
                    postQuantumEnabled = OhttpPostQuantumAppConfig.MAINNET_ENABLED,
                ),
            testnet =
                OhttpBuildConfiguration.NetworkValues(
                    gatewayHost = AppConfig.Ohttp.GATEWAY_HOST_TESTNET,
                    relayUrl = AppConfig.Ohttp.RELAY_URL_TESTNET,
                    keysDnsName = AppConfig.Ohttp.KEYS_DNS_NAME_TESTNET,
                    signingPublicKey = AppConfig.Ohttp.SIGNING_PUBKEY_TESTNET,
                    relayUrls = AppConfig.Ohttp.RELAY_URLS_TESTNET,
                    relayWeightsPublicKey = AppConfig.Ohttp.RELAY_WEIGHTS_PUBKEY_TESTNET,
                    postQuantum = OhttpPostQuantumAppConfig.testnet,
                    postQuantumEnabled = OhttpPostQuantumAppConfig.TESTNET_ENABLED,
                ),
            envelopeV2StateDirectory = File(noBackupFilesDir, OHTTP_ENVELOPE_V2_DIRECTORY).absolutePath,
        )
    }

    /**
     * Kicks off the SDK's native-library load off the main thread during app startup, so the
     * one-time [System.loadLibrary] cost is already paid (overlapping the splash/authentication
     * screens) before the Synchronizer is constructed, shortening its cold-start critical path.
     * Best-effort: if it fails, [Synchronizer.new] will simply load the library lazily as before.
     */
    private fun preloadSdkNativeLibrary() {
        applicationScope.launch(Dispatchers.Default) {
            runCatching { Synchronizer.preloadNativeLibrary() }
                .onFailure { Twig.info { "SDK native library preload failed; will load lazily: $it" } }
        }
    }

    private fun configureLogging() {
        Twig.initialize(applicationContext)
        Twig.info { "Starting application…" }

        if (!BuildConfig.DEBUG) {
            // In release builds, logs should be stripped by R8 rules
            Twig.assertLoggingStripped()
        }
    }

    /**
     * The `:crash` secondary process only hosts `ExceptionReceiver` and the crash content
     * provider, which are Koin-free — everything below this check assumes Koin is started.
     * [co.electriccoin.zcash.crash.android.GlobalCrashReporter.register] has its own copy of the
     * same `:crash` suffix check, using a constant `internal` to crash-android-lib, so the literal
     * is deliberately repeated here rather than shared.
     */
    private fun isCrashProcess() = ProcessNameCompat.getProcessName(this).endsWith(CRASH_PROCESS_NAME_SUFFIX)

    private fun configureStrictMode() {
        if (BuildConfig.DEBUG) {
            StrictModeCompat.enableStrictMode(BuildConfig.IS_STRICT_MODE_CRASH_ENABLED)
        }
    }

    private fun configureAnalytics() {
        if (GlobalCrashReporter.register(this, getAvailableCrashReporters())) {
            applicationScope.launch {
                crashReportingStorageProvider.observe().collect {
                    Twig.debug { "Is crashlytics enabled: $it" }
                    if (it == true) {
                        GlobalCrashReporter.enable()
                    } else {
                        GlobalCrashReporter.disableAndDelete()
                    }
                }
            }
        }
    }
}

/**
 * Kept in sync with `GlobalCrashReporter`'s own copy of this suffix — see [isCrashProcess].
 */
private const val CRASH_PROCESS_NAME_SUFFIX = ":crash"

/** App-private, kept across restarts and updates, never backed up; the SDK creates it. */
private const val OHTTP_ENVELOPE_V2_DIRECTORY = "ohttp-envelope-v2"
