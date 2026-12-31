package co.electriccoin.zcash.ui.common.usecase

import android.content.Context
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.accountlist.AccountListArgs
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.taxexport.TaxExport
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import kotlin.io.path.createTempDirectory
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Work that closes its screen when it ends pops that screen only: the back gesture may have popped it meanwhile, and
 * the screen below must stay.
 */
class LateBackNavigationTest {
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)

    private var screenOnTop: KClass<*> = HomeArgs::class

    private val commands = navigationRouter.recordCustomCommands { screenOnTop }

    private val accountDataSource =
        mockk<AccountDataSource>(relaxed = true) { coEvery { getSelectedAccount() } returns mockk<ZodlAccount>() }

    @Test
    fun theTaxExportClosesOnlyItsOwnScreen() =
        runTest {
            val cache = createTempDirectory().toFile()
            val context =
                mockk<Context> {
                    every { cacheDir } returns cache
                    every { getString(any()) } returns "text"
                }
            val export =
                ExportTaxUseCase(
                    transactionRepository = mockk { coEvery { getTransactions() } returns emptyList() },
                    accountDataSource = accountDataSource,
                    versionInfoProvider = mockk(relaxed = true),
                    context = context,
                    navigationRouter = navigationRouter,
                    viewOnlyContent = mockk(),
                )

            export()
            assertEquals(1, cache.list()?.size)
            assertClosesOnly(TaxExport::class) { export() }
            cache.deleteRecursively()
        }

    @Test
    fun selectingAnAccountClosesOnlyTheAccountList() =
        runTest {
            val account = mockk<WalletAccount>()
            val select = SelectWalletAccountUseCase(accountDataSource, navigationRouter)

            select(account)
            coVerify(exactly = 1) { accountDataSource.selectAccount(account) }
            assertClosesOnly(AccountListArgs::class) { select(account) }
        }

    private suspend fun assertClosesOnly(route: KClass<*>, work: suspend () -> Unit) {
        assertTrue(commands.isEmpty())
        verify(exactly = 0) { navigationRouter.back() }
        screenOnTop = route
        work()
        assertEquals(listOf<NavigationCommand>(NavigationCommand.Back), commands)
    }
}
