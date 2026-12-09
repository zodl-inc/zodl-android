package co.electriccoin.zcash.di

import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.AccountDataSourceImpl
import co.electriccoin.zcash.ui.common.datasource.ExchangeRateDataSource
import co.electriccoin.zcash.ui.common.datasource.ExchangeRateDataSourceImpl
import co.electriccoin.zcash.ui.common.datasource.FiatCurrencyDataSource
import co.electriccoin.zcash.ui.common.datasource.FiatCurrencyDataSourceImpl
import co.electriccoin.zcash.ui.common.datasource.GiftCardDataSource
import co.electriccoin.zcash.ui.common.datasource.GiftCardDataSourceImpl
import co.electriccoin.zcash.ui.common.datasource.MaxSendAmountDataSource
import co.electriccoin.zcash.ui.common.datasource.MaxSendAmountDataSourceImpl
import co.electriccoin.zcash.ui.common.datasource.MessageAvailabilityDataSource
import co.electriccoin.zcash.ui.common.datasource.MessageAvailabilityDataSourceImpl
import co.electriccoin.zcash.ui.common.datasource.NearSwapDataSource
import co.electriccoin.zcash.ui.common.datasource.ProposalDataSource
import co.electriccoin.zcash.ui.common.datasource.ProposalDataSourceImpl
import co.electriccoin.zcash.ui.common.datasource.RestoreTimestampDataSource
import co.electriccoin.zcash.ui.common.datasource.RestoreTimestampDataSourceImpl
import co.electriccoin.zcash.ui.common.datasource.SwapAddressResolver
import co.electriccoin.zcash.ui.common.datasource.SwapDataSource
import co.electriccoin.zcash.ui.common.datasource.SwapkitProviderConfig
import co.electriccoin.zcash.ui.common.datasource.SwapkitSwapDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSourceImpl
import co.electriccoin.zcash.ui.common.datasource.ZashiSpendingKeyDataSource
import co.electriccoin.zcash.ui.common.datasource.ZashiSpendingKeyDataSourceImpl
import co.electriccoin.zcash.ui.common.model.SwapProvider
import org.koin.core.module.dsl.singleOf
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

val dataSourceModule =
    module {
        singleOf(::AccountDataSourceImpl) bind AccountDataSource::class
        singleOf(::ZashiSpendingKeyDataSourceImpl) bind ZashiSpendingKeyDataSource::class
        singleOf(::ProposalDataSourceImpl) bind ProposalDataSource::class
        singleOf(::MaxSendAmountDataSourceImpl) bind MaxSendAmountDataSource::class
        singleOf(::RestoreTimestampDataSourceImpl) bind RestoreTimestampDataSource::class
        singleOf(::MessageAvailabilityDataSourceImpl) bind MessageAvailabilityDataSource::class
        singleOf(::WalletSnapshotDataSourceImpl) bind WalletSnapshotDataSource::class
        singleOf(::SwapAddressResolver)
        single<SwapDataSource>(named(SwapProvider.NEAR)) {
            NearSwapDataSource(
                nearApiProvider = get(),
                tokenIconProvider = get(),
                tokenNameProvider = get(),
                blockchainProvider = get(),
                addressResolver = get(),
            )
        }
        single {
            SwapkitSwapDataSource(
                configs = SwapkitProviderConfig.ALL,
                swapkitApiProvider = get(),
                tokenIconProvider = get(),
                tokenNameProvider = get(),
                blockchainProvider = get(),
                addressResolver = get(),
            )
        }
        singleOf(::ExchangeRateDataSourceImpl) bind ExchangeRateDataSource::class
        single<FiatCurrencyDataSource> { FiatCurrencyDataSourceImpl(cmcApiProvider = get()) }
        singleOf(::GiftCardDataSourceImpl) bind GiftCardDataSource::class
    }
