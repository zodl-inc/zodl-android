package co.electriccoin.zcash.ui.screen.taxexport

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.usecase.ExportTaxResult
import co.electriccoin.zcash.ui.common.usecase.ExportTaxUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

class TaxExportViewModel(
    getSelectedWalletAccount: GetSelectedWalletAccountUseCase,
    private val exportTax: ExportTaxUseCase,
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val missingDetailsSheet = MutableStateFlow<ZashiConfirmationState?>(null)

    private var exportJob: Job? = null

    val state: StateFlow<TaxExportState> =
        combine(getSelectedWalletAccount.observe(), missingDetailsSheet) { account, sheet ->
            createState(account, sheet)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
            initialValue = createState(null, null)
        )

    private fun createState(selectedAccount: WalletAccount?, missingDetailsSheet: ZashiConfirmationState?) =
        TaxExportState(
            exportButton =
                ButtonState(
                    text = stringRes(R.string.taxExport_download),
                    hapticFeedbackType = HapticFeedbackType.Confirm,
                    onClick = ::onExportClick
                ),
            back = predictiveBack,
            text =
                stringRes(
                    R.string.taxExport_desc,
                    when (selectedAccount) {
                        is KeystoneAccount -> stringRes(R.string.accounts_keystone)
                        is LedgerAccount -> stringRes(R.string.accounts_ledger)
                        is ViewOnlyAccount -> selectedAccount.name
                        else -> stringRes(R.string.accounts_zashi)
                    }
                ),
            missingDetailsSheet = missingDetailsSheet
        )

    private fun onExportClick() {
        if (exportJob?.isActive == true) return
        exportJob =
            viewModelScope.launch {
                when (exportTax()) {
                    ExportTaxResult.EXPORTED -> {
                        Unit
                    }

                    ExportTaxResult.DETAILS_MISSING -> {
                        missingDetailsSheet.update {
                            missingDetailsSheetState(
                                onExportAnyway = ::onExportAnywayClick,
                                onCancel = ::onMissingDetailsDismiss
                            )
                        }
                    }
                }
            }
    }

    /** The export closes the screen, so it waits for the sheet to hide. */
    @Suppress("MagicNumber")
    private fun onExportAnywayClick() {
        if (exportJob?.isActive == true) return
        missingDetailsSheet.update { null }
        exportJob =
            viewModelScope.launch {
                delay(350.milliseconds)
                exportTax.exportAnyway()
            }
    }

    private fun onMissingDetailsDismiss() = missingDetailsSheet.update { null }

    private fun onBack() {
        navigationRouter.back()
    }
}
