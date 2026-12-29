package co.electriccoin.zcash.ui.common.usecase

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import cash.z.ecc.android.sdk.model.BlockHeight
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.TransactionId
import cash.z.ecc.android.sdk.model.TransactionOverview
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.zodlAccount
import co.electriccoin.zcash.ui.common.repository.ReceiveTransaction
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.repository.Transaction
import co.electriccoin.zcash.ui.common.repository.TransactionRepository
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.taxexport.TaxExport
import co.electriccoin.zcash.ui.util.FileShareUtil
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.Year
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * With Tor on, the wallet is synced before the details of its transactions arrive, and a file written then would keep
 * wrong amounts, fees or types for good.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExportTaxUseCaseTest {
    private val cache = createTempDirectory().toFile()
    private val startedIntents = mutableListOf<Intent>()
    private val context: Context =
        object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getCacheDir(): File = cache

            override fun startActivity(intent: Intent) {
                startedIntents += intent
            }
        }
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val commands = navigationRouter.recordCustomCommands { TaxExport::class }
    private val transactionRepository = mockk<TransactionRepository>()

    private val exportedYear = Year.now().minusYears(1)
    private val inExportedYear = middleOf(exportedYear)

    @BeforeTest
    fun setUp() {
        mockkObject(FileShareUtil)
        every {
            FileShareUtil.newShareContentIntent(any(), any<File>(), any(), any(), any(), any())
        } returns Intent()
    }

    @AfterTest
    fun tearDown() {
        unmockkObject(FileShareUtil)
        cache.deleteRecursively()
    }

    @Test
    fun aSendMissingItsDetailsStopsTheExport() = assertNothingIsExported(send(overview = missing()))

    @Test
    fun aRestoredShieldingThatLooksLikeAReceiveStopsTheExport() =
        assertNothingIsExported(receive(overview = missing()))

    @Test
    fun aMigrationThatShowsOnlyItsFeeStopsTheExport() =
        assertNothingIsExported(send(amount = FEE, fee = null, overview = missing()))

    @Test
    fun oneMissingTransactionAmongCompleteOnesStopsTheExport() =
        assertNothingIsExported(send(), receive(), receive(overview = missing()))

    @Test
    fun aTransactionOutsideTheExportedYearDoesNotStopTheExport() =
        runTest {
            val export =
                export(
                    send(),
                    send(timestamp = middleOf(exportedYear.minusYears(1)), overview = missing()),
                    receive(timestamp = middleOf(exportedYear.plusYears(1)), overview = missing())
                )

            assertEquals(ExportTaxResult.EXPORTED, export())
            assertExported(sendRow)
        }

    @Test
    fun anUnminedTransactionDoesNotStopTheExport() =
        runTest {
            val export = export(send(overview = overview(isMined = false, hasDetails = false)))

            assertEquals(ExportTaxResult.EXPORTED, export())
            assertExported(sendRow)
        }

    @Test
    fun completeTransactionsAreExportedFromOneRead() =
        runTest {
            val export = export(send(), receive())

            assertEquals(ExportTaxResult.EXPORTED, export())
            assertExported(sendRow, receiveRow)
            coVerify(exactly = 1) { transactionRepository.getTransactions() }
        }

    @Test
    fun exportAnywayWritesTheFileWithTheMissingDetails() =
        runTest {
            export(send(fee = null, overview = missing())).exportAnyway()

            assertExported("${date()},,,0.0011,ZEC,0.000,ZEC,")
        }

    private fun assertNothingIsExported(vararg transactions: Transaction) =
        runTest {
            assertEquals(ExportTaxResult.DETAILS_MISSING, export(*transactions)())

            assertTrue(cache.list().orEmpty().isEmpty())
            assertTrue(startedIntents.isEmpty())
            assertTrue(commands.isEmpty())
        }

    private fun assertExported(vararg rows: String) {
        val file = File(cache, "Zodl_Transaction_History_$exportedYear.csv")
        assertEquals(rows.toList(), file.readLines().drop(1))
        assertEquals(1, startedIntents.size)
        assertEquals(listOf<NavigationCommand>(NavigationCommand.Back), commands)
    }

    private fun export(vararg transactions: Transaction): ExportTaxUseCase {
        coEvery { transactionRepository.getTransactions() } returns transactions.toList()
        return ExportTaxUseCase(
            transactionRepository = transactionRepository,
            accountDataSource = mockk<AccountDataSource> { coEvery { getSelectedAccount() } returns zodlAccount() },
            versionInfoProvider = mockk(relaxed = true),
            context = context,
            navigationRouter = navigationRouter,
            viewOnlyContent = mockk(),
        )
    }

    private fun send(
        amount: Zatoshi = AMOUNT + FEE,
        fee: Zatoshi? = FEE,
        timestamp: Instant = inExportedYear,
        overview: TransactionOverview = overview(),
    ) = SendTransaction.Success(ID, amount, timestamp, 0, fee, emptyList(), overview, null)

    private fun receive(
        timestamp: Instant = inExportedYear,
        overview: TransactionOverview = overview(),
    ) = ReceiveTransaction.Success(ID, AMOUNT, timestamp, 0, emptyList(), overview, null)

    private fun missing() = overview(hasDetails = false)

    private fun overview(isMined: Boolean = true, hasDetails: Boolean = true) =
        mockk<TransactionOverview> {
            every { minedHeight } returns if (isMined) BlockHeight.new(3_000_000L) else null
            every { raw } returns if (hasDetails) FirstClassByteArray(ByteArray(1)) else null
        }

    private fun middleOf(year: Year): Instant = Instant.parse("$year-06-15T12:00:00Z")

    private fun date() = "06/15/$exportedYear 12:00:00"

    private val sendRow get() = "${date()},,,0.001,ZEC,0.0001,ZEC,"

    private val receiveRow get() = "${date()},0.001,ZEC,,,,,"

    private companion object {
        val ID = TransactionId.new(ByteArray(32))
        val AMOUNT = Zatoshi(100_000)
        val FEE = Zatoshi(10_000)
    }
}
