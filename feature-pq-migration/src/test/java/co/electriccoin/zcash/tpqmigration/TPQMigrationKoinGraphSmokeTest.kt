package co.electriccoin.zcash.tpqmigration

import co.electriccoin.zcash.tpqmigration.di.featureTPQMigrationModule
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.migration.MigrationNavigator
import co.electriccoin.zcash.ui.common.provider.IsTPQBannerDismissedStorageProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationNavContributor
import co.electriccoin.zcash.ui.common.usecase.GetIsTPQAvailableUseCase
import co.electriccoin.zcash.ui.common.usecase.GetIsTPQMovePendingUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedAccountBalanceUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSpendableBalancePoolsUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTPQBalanceUseCase
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.tpqmigration.addressinfo.TPQMigrationAddressInfoVM
import co.electriccoin.zcash.ui.screen.tpqmigration.announcement.TPQMigrationAnnouncementArgs
import co.electriccoin.zcash.ui.screen.tpqmigration.announcement.TPQMigrationAnnouncementVM
import co.electriccoin.zcash.ui.screen.tpqmigration.editamount.TPQMigrationEditAmountVM
import co.electriccoin.zcash.ui.screen.tpqmigration.help.TPQMigrationHelpVM
import co.electriccoin.zcash.ui.screen.tpqmigration.selectfunds.TPQMigrationSelectFundsVM
import io.mockk.mockk
import io.mockk.verify
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertNotNull

class TPQMigrationKoinGraphSmokeTest {
    private val router = mockk<NavigationRouter>(relaxed = true)

    private val koin =
        koinApplication {
            modules(
                featureTPQMigrationModule,
                module {
                    single<NavigationRouter> { router }
                    single { mockk<NavigateToErrorUseCase>(relaxed = true) }
                    single { mockk<ZashiProposalRepository>(relaxed = true) }
                    single { mockk<AccountDataSource>(relaxed = true) }
                    single { mockk<ExchangeRateRepository>(relaxed = true) }
                    single { mockk<SwapRepository>(relaxed = true) }
                    single { mockk<GetSpendableBalancePoolsUseCase>(relaxed = true) }
                    single { mockk<GetTPQBalanceUseCase>(relaxed = true) }
                    single { mockk<GetSelectedAccountBalanceUseCase>(relaxed = true) }
                    single { mockk<GetIsTPQAvailableUseCase>(relaxed = true) }
                    single { mockk<GetIsTPQMovePendingUseCase>(relaxed = true) }
                    single { mockk<IsTPQBannerDismissedStorageProvider>(relaxed = true) }
                    single { mockk<SynchronizerProvider>(relaxed = true) }
                    single { mockk<MigrationNavigator>(relaxed = true) }
                }
            )
        }.koin

    @Test
    fun contractsResolve() {
        assertNotNull(koin.get<TPQMigrationNavContributor>())
        assertNotNull(koin.get<TPQMigrationEntry>())
    }

    @Test
    fun allViewModelsResolve() {
        assertNotNull(koin.get<TPQMigrationSelectFundsVM>())
        assertNotNull(koin.get<TPQMigrationEditAmountVM>())
        assertNotNull(koin.get<TPQMigrationAnnouncementVM>())
        assertNotNull(koin.get<TPQMigrationHelpVM>())
        assertNotNull(koin.get<TPQMigrationAddressInfoVM>())
    }

    @Test
    fun entryOpensTheAnnouncementFromTheEntryPoints() {
        koin.get<TPQMigrationEntry>().navigateToAnnouncement()

        verify(exactly = 1) { router.forward(TPQMigrationAnnouncementArgs) }
    }
}
