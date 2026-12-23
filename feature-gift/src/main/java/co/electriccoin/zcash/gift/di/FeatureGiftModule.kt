package co.electriccoin.zcash.gift.di

import co.electriccoin.zcash.gift.GiftAppHooksImpl
import co.electriccoin.zcash.gift.GiftNavContributorImpl
import co.electriccoin.zcash.gift.GiftNavigatorImpl
import co.electriccoin.zcash.gift.GiftResourcesImpl
import co.electriccoin.zcash.ui.common.datasource.GiftCardDataSource
import co.electriccoin.zcash.ui.common.datasource.GiftCardDataSourceImpl
import co.electriccoin.zcash.ui.common.gift.GiftAppHooks
import co.electriccoin.zcash.ui.common.gift.GiftNavContributor
import co.electriccoin.zcash.ui.common.gift.GiftNavigator
import co.electriccoin.zcash.ui.common.gift.GiftResources
import co.electriccoin.zcash.ui.common.repository.GiftCardLinkStore
import co.electriccoin.zcash.ui.common.repository.GiftCardLinkStoreImpl
import co.electriccoin.zcash.ui.common.repository.GiftCardRepository
import co.electriccoin.zcash.ui.common.repository.GiftCardRepositoryImpl
import co.electriccoin.zcash.ui.common.usecase.GetGiftCardDestinationAddressUseCase
import co.electriccoin.zcash.ui.common.usecase.NavigateToRedeemGiftCardUseCase
import co.electriccoin.zcash.ui.common.usecase.SweepOrphanedGiftCardWalletsUseCase
import co.electriccoin.zcash.ui.screen.redeemgift.RedeemGiftVM
import co.electriccoin.zcash.ui.screen.redeemgift.ScanGiftCardVM
import co.electriccoin.zcash.ui.screen.redeemgift.paste.PasteGiftCardLinkVM
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.bind
import org.koin.dsl.module

/**
 * Everything the gift card feature contributes to the app's Koin graph — its data source, repositories, use cases,
 * view models, and the implementations of ui-lib's gift contracts (see GiftContracts.kt). Wired in
 * ZcashApplication.startKoin next to the ledger, migration and voting modules.
 */
val featureGiftModule =
    module {
        singleOf(::GiftNavContributorImpl) bind GiftNavContributor::class
        singleOf(::GiftNavigatorImpl) bind GiftNavigator::class
        singleOf(::GiftAppHooksImpl) bind GiftAppHooks::class
        singleOf(::GiftResourcesImpl) bind GiftResources::class

        singleOf(::GiftCardDataSourceImpl) bind GiftCardDataSource::class

        singleOf(::GiftCardRepositoryImpl) bind GiftCardRepository::class
        singleOf(::GiftCardLinkStoreImpl) bind GiftCardLinkStore::class

        factoryOf(::GetGiftCardDestinationAddressUseCase)
        factoryOf(::NavigateToRedeemGiftCardUseCase)
        factoryOf(::SweepOrphanedGiftCardWalletsUseCase)

        viewModelOf(::ScanGiftCardVM)
        viewModelOf(::PasteGiftCardLinkVM)
        viewModelOf(::RedeemGiftVM)
    }
