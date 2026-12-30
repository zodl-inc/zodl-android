package co.electriccoin.zcash.di

import android.app.Application
import cash.z.ecc.android.sdk.model.ZcashNetwork
import cash.z.ecc.sdk.type.fromResources
import co.electriccoin.zcash.ui.common.datasource.SwapDataSource
import co.electriccoin.zcash.ui.common.datasource.SwapkitProviderConfig
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.privateconnection.PrivateConnectionHealthOwner
import co.electriccoin.zcash.ui.common.privateconnection.PrivateConnectionHealthOwnerImpl
import co.electriccoin.zcash.ui.common.privateconnection.PrivateConnectionProbe
import co.electriccoin.zcash.ui.common.privateconnection.RequestHealthDetection
import co.electriccoin.zcash.ui.common.provider.SwapAssetCacheProvider
import co.electriccoin.zcash.ui.common.repository.ApplicationStateRepository
import co.electriccoin.zcash.ui.common.repository.ApplicationStateRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.AutomaticServerRepository
import co.electriccoin.zcash.ui.common.repository.AutomaticServerRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.BiometricRepository
import co.electriccoin.zcash.ui.common.repository.BiometricRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.ConfigurationRepository
import co.electriccoin.zcash.ui.common.repository.ConfigurationRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.EphemeralAddressRepository
import co.electriccoin.zcash.ui.common.repository.EphemeralAddressRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.EvaluationInterval
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.FiatCurrencyRepository
import co.electriccoin.zcash.ui.common.repository.FiatCurrencyRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.FlexaRepository
import co.electriccoin.zcash.ui.common.repository.FlexaRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.HomeMessageCacheRepository
import co.electriccoin.zcash.ui.common.repository.HomeMessageCacheRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.MINIMUM_EVALUATION_INTERVAL
import co.electriccoin.zcash.ui.common.repository.MigrationSendRepository
import co.electriccoin.zcash.ui.common.repository.MigrationSendRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.MockOrchardBalanceRepository
import co.electriccoin.zcash.ui.common.repository.MockOrchardBalanceRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.SwapkitSwapRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.TPQSpendWarningRepository
import co.electriccoin.zcash.ui.common.repository.TPQSpendWarningRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.TorFailureRepository
import co.electriccoin.zcash.ui.common.repository.TorFailureRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.TransactionFilterRepository
import co.electriccoin.zcash.ui.common.repository.TransactionFilterRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.TransactionRepository
import co.electriccoin.zcash.ui.common.repository.TransactionRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatusRepository
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatusRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.WalletRepository
import co.electriccoin.zcash.ui.common.repository.WalletRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.WalletSnapshotRepository
import co.electriccoin.zcash.ui.common.repository.WalletSnapshotRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepositoryImpl
import org.koin.core.module.dsl.singleOf
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

/**
 * The NEAR quote source, the only provider-qualified [SwapRepository]: no other provider has a source of its own, so
 * looking one up fails instead of resolving another provider's source.
 */
private val NEAR_SWAP_SOURCE = named(SwapProvider.NEAR)

/**
 * The SwapKit quote source of every provider in [SwapkitProviderConfig.ALL]. Mainnet only: SwapKit is reached through
 * the OHTTP gateway alias `swapkit.zodl.com`, which has no testnet route, so a testnet build never resolves it. It is
 * resolved only while [SWAPKIT_SWITCHED_ON] is `true`, so with the switch off no build creates it.
 */
internal val SWAPKIT_SWAP_SOURCE = named("swap_source_swapkit")

/**
 * Whether the SwapKit providers are switched on, [SwapkitProviderConfig.IS_SWITCHED_ON] unless a graph overrides it.
 */
internal val SWAPKIT_SWITCHED_ON = named("swapkit_switched_on")

val repositoryModule =
    module {
        singleOf(::WalletRepositoryImpl) bind WalletRepository::class
        singleOf(::ConfigurationRepositoryImpl) bind ConfigurationRepository::class
        single<ExchangeRateRepository> {
            ExchangeRateRepositoryImpl(
                isExchangeRateEnabledStorageProvider = get(),
                preferredFiatProvider = get(),
                exchangeRateDataSource = get(),
                synchronizerProvider = get(),
                isTorEnabledStorageProvider = get(),
                isCurrencyConversionAllowedProvider = get(),
            )
        }
        singleOf(::FiatCurrencyRepositoryImpl) bind FiatCurrencyRepository::class
        singleOf(::FlexaRepositoryImpl) bind FlexaRepository::class
        singleOf(::BiometricRepositoryImpl) bind BiometricRepository::class
        singleOf(::KeystoneProposalRepositoryImpl) bind KeystoneProposalRepository::class
        singleOf(::TransactionRepositoryImpl) bind TransactionRepository::class
        singleOf(::TransactionFilterRepositoryImpl) bind TransactionFilterRepository::class
        singleOf(::ZashiProposalRepositoryImpl) bind ZashiProposalRepository::class
        singleOf(::TPQSpendWarningRepositoryImpl) bind TPQSpendWarningRepository::class
        singleOf(::HomeMessageCacheRepositoryImpl) bind HomeMessageCacheRepository::class
        singleOf(::WalletSnapshotRepositoryImpl) bind WalletSnapshotRepository::class
        singleOf(::WalletConnectionStatusRepositoryImpl) bind WalletConnectionStatusRepository::class
        singleOf(::TorFailureRepositoryImpl) bind TorFailureRepository::class
        singleOf(::SlowTorOfferRepositoryImpl) bind SlowTorOfferRepository::class
        singleOf(::MigrationSendRepositoryImpl) bind MigrationSendRepository::class
        singleOf(::ApplicationStateRepositoryImpl) bind ApplicationStateRepository::class
        single { EvaluationInterval(minimumInterval = MINIMUM_EVALUATION_INTERVAL) }
        // The request-health outage detection (MOB-2300), on in every build type: the outage is confirmed from the
        // evidence of the OHTTP requests, and the previous probe with two confirmations no longer reports it.
        single { RequestHealthDetection { true } }
        single { PrivateConnectionProbe(application = get()) }
        single<PrivateConnectionHealthOwner> {
            PrivateConnectionHealthOwnerImpl(
                synchronizerProvider = get(),
                probe = get(),
                applicationStateProvider = get(),
                appAccessLockProvider = get(),
                networkConnectivityProvider = get(),
            )
        }
        singleOf(::AutomaticServerRepositoryImpl) bind AutomaticServerRepository::class
        single<SwapRepository> { get<SwapAggregatorRepository>() }
        single<SwapRepository>(NEAR_SWAP_SOURCE) {
            SwapRepositoryImpl(
                provider = SwapProvider.NEAR,
                swapDataSource = get<SwapDataSource>(named(SwapProvider.NEAR)),
                swapAssetCacheProvider = get<SwapAssetCacheProvider>(named(SwapProvider.NEAR)),
            )
        }
        single<SwapRepository>(SWAPKIT_SWAP_SOURCE) {
            SwapkitSwapRepositoryImpl(
                swapDataSource = get(),
                swapAssetCacheProviders =
                    SwapkitProviderConfig.ALL.associate { config ->
                        config.provider to get<SwapAssetCacheProvider>(named(config.provider))
                    },
            )
        }
        single(SWAPKIT_SWITCHED_ON) { SwapkitProviderConfig.IS_SWITCHED_ON }
        single<SwapAggregatorRepository> {
            val isMainnet = ZcashNetwork.fromResources(get<Application>()) == ZcashNetwork.Mainnet
            SwapAggregatorRepositoryImpl(
                sources =
                    listOfNotNull(
                        get<SwapRepository>(NEAR_SWAP_SOURCE),
                        if (isMainnet && get<Boolean>(SWAPKIT_SWITCHED_ON)) {
                            get<SwapRepository>(SWAPKIT_SWAP_SOURCE)
                        } else {
                            null
                        }
                    )
            )
        }
        singleOf(::EphemeralAddressRepositoryImpl) bind EphemeralAddressRepository::class
        singleOf(::MockOrchardBalanceRepositoryImpl) bind MockOrchardBalanceRepository::class
    }
