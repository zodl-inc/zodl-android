package co.electriccoin.zcash.ui.common.usecase

import android.content.Context
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.GetVersionInfoProvider
import co.electriccoin.zcash.ui.common.repository.ReceiveTransaction
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.repository.ShieldTransaction
import co.electriccoin.zcash.ui.common.repository.Transaction
import co.electriccoin.zcash.ui.common.repository.TransactionRepository
import co.electriccoin.zcash.ui.common.repository.isMissingDetails
import co.electriccoin.zcash.ui.common.viewonly.ViewOnlyContent
import co.electriccoin.zcash.ui.design.util.TickerLocation.HIDDEN
import co.electriccoin.zcash.ui.design.util.getString
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.ifOnTop
import co.electriccoin.zcash.ui.screen.taxexport.TaxExport
import co.electriccoin.zcash.ui.util.CURRENCY_TICKER
import co.electriccoin.zcash.ui.util.FileShareUtil
import co.electriccoin.zcash.ui.util.FileShareUtil.ZASHI_INTERNAL_DATA_MIME_TYPE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Year
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

enum class ExportTaxResult {
    /** The file was written and offered for sharing. */
    EXPORTED,

    /** Nothing was written: a transaction of the exported year is still missing its details. */
    DETAILS_MISSING
}

/**
 * Exports the transactions of the previous calendar year to a CSV file and offers it for sharing.
 *
 * With Tor on, a wallet is synced before the details of its transactions arrive, and until then their amounts, fees
 * and types can be wrong. [invoke] writes no file in that case. The details of a transaction can also stay missing for
 * good, when a server does not know it, so [exportAnyway] writes the file as it is.
 */
class ExportTaxUseCase(
    private val transactionRepository: TransactionRepository,
    private val accountDataSource: AccountDataSource,
    private val versionInfoProvider: GetVersionInfoProvider,
    private val context: Context,
    private val navigationRouter: NavigationRouter,
    private val viewOnlyContent: ViewOnlyContent,
) {
    suspend operator fun invoke(): ExportTaxResult =
        withContext(Dispatchers.IO) {
            val year = previousYear()
            val transactions = getTransactions(year)
            if (transactions.any { it.overview.isMissingDetails }) {
                ExportTaxResult.DETAILS_MISSING
            } else {
                export(year, transactions)
                ExportTaxResult.EXPORTED
            }
        }

    suspend fun exportAnyway() =
        withContext(Dispatchers.IO) {
            val year = previousYear()
            export(year, getTransactions(year))
        }

    private fun previousYear() = Year.now().minusYears(1)

    private suspend fun getTransactions(year: Year) =
        transactionRepository
            .getTransactions()
            .filter { it.timestamp?.atZone(ZoneOffset.UTC)?.year == year.value }

    private suspend fun export(year: Year, transactions: List<Transaction>) {
        val outputFile =
            File(
                context.cacheDir,
                when (accountDataSource.getSelectedAccount()) {
                    is KeystoneAccount -> {
                        "Keystone_Transaction_History_$year.csv"
                    }

                    is LedgerAccount -> {
                        "Ledger_Transaction_History_$year.csv"
                    }

                    is ViewOnlyAccount -> {
                        "${viewOnlyContent.taxExportFileNamePrefix}_Transaction_History_$year.csv"
                    }

                    is ZodlAccount -> {
                        "Zodl_Transaction_History_$year.csv"
                    }
                }
            )

        writeCsvToFile(
            outputFile = outputFile,
            data = getCsvEntries(transactions)
        )

        runCatching {
            val intent =
                FileShareUtil.newShareContentIntent(
                    context = context,
                    file = outputFile,
                    shareText = context.getString(R.string.taxExport_taxFile),
                    sharePickerText = context.getString(R.string.taxExport_taxFile),
                    versionInfo = versionInfoProvider(),
                    fileType = ZASHI_INTERNAL_DATA_MIME_TYPE
                )

            context.startActivity(intent)
        }

        navigationRouter.ifOnTop(TaxExport::class, NavigationCommand.Back)
    }

    private fun writeCsvToFile(
        outputFile: File,
        data: List<CsvEntry>
    ) {
        outputFile.outputStream().bufferedWriter().use { writer ->
            writer.write(
                listOf(
                    context.getString(R.string.tax_export_date),
                    context.getString(R.string.tax_export_received_quantity),
                    context.getString(R.string.tax_export_received_currency),
                    context.getString(R.string.tax_export_sent_quantity),
                    context.getString(R.string.tax_export_sent_currency),
                    context.getString(R.string.tax_export_fee_amount),
                    context.getString(R.string.tax_export_fee_currency),
                    context.getString(R.string.tax_export_tag)
                ).joinToString(separator = CSV_SEPARATOR)
            )
            writer.newLine()

            data.forEach {
                writer.write(
                    listOf(
                        it.date,
                        it.receivedQuantity,
                        it.receivedCurrency,
                        it.sentQuantity,
                        it.sentCurrency,
                        it.feeAmount,
                        it.feeCurrency,
                        it.tag,
                    ).joinToString(separator = CSV_SEPARATOR)
                )
                writer.newLine()
            }

            writer.flush()
        }
    }

    private fun getCsvEntries(transactions: List<Transaction>) =
        transactions
            .mapNotNull { transaction ->
                val dateString =
                    transaction.timestamp?.let {
                        val formatter =
                            DateTimeFormatter
                                .ofPattern("MM/dd/yyyy HH:mm:ss")
                                .withZone(ZoneOffset.UTC)

                        formatter.format(it)
                    } ?: return@mapNotNull null

                when (transaction) {
                    is SendTransaction.Success,
                    is SendTransaction.Pending -> {
                        val fee = transaction.fee

                        val sentQuantity =
                            if (fee != null) {
                                stringRes(transaction.amount - fee, HIDDEN)
                            } else {
                                stringRes(transaction.amount, HIDDEN)
                            }

                        CsvEntry(
                            date = dateString,
                            receivedQuantity = "",
                            receivedCurrency = "",
                            sentQuantity = sentQuantity.getString(context),
                            sentCurrency = CURRENCY_TICKER,
                            feeAmount = stringRes(fee ?: Zatoshi(0), HIDDEN).getString(context),
                            feeCurrency = CURRENCY_TICKER,
                            tag = ""
                        )
                    }

                    is SendTransaction.Failed -> {
                        null
                    }

                    is ReceiveTransaction.Success,
                    is ReceiveTransaction.Pending -> {
                        CsvEntry(
                            date = dateString,
                            receivedQuantity = stringRes(transaction.amount, HIDDEN).getString(context),
                            receivedCurrency = CURRENCY_TICKER,
                            sentQuantity = "",
                            sentCurrency = "",
                            feeAmount = "",
                            feeCurrency = "",
                            tag = ""
                        )
                    }

                    is ReceiveTransaction.Failed -> {
                        null
                    }

                    is ShieldTransaction.Success,
                    is ShieldTransaction.Pending,
                    is ShieldTransaction.Failed -> {
                        null
                    }
                }
            }
}

private data class CsvEntry(
    val date: String,
    val receivedQuantity: String,
    val receivedCurrency: String,
    val sentQuantity: String,
    val sentCurrency: String,
    val feeAmount: String,
    val feeCurrency: String,
    val tag: String,
)

private const val CSV_SEPARATOR = ","
