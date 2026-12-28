package co.electriccoin.zcash.ui.screen.taxexport

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes

data class TaxExportState(
    val text: StringResource,
    val exportButton: ButtonState,
    val back: BackNavigation,
    val missingDetailsSheet: ZashiConfirmationState? = null,
) {
    companion object {
        val preview: TaxExportState =
            TaxExportState(
                text = stringRes(R.string.taxExport_desc, stringRes(R.string.accounts_zashi)),
                exportButton = ButtonState(text = stringRes(R.string.taxExport_download), onClick = {}),
                back = BackNavigation.PredictiveBack {},
            )

        val previewMissingDetails: TaxExportState =
            preview.copy(missingDetailsSheet = missingDetailsSheetState(onExportAnyway = {}, onCancel = {}))
    }
}

/** Shown instead of exporting while transactions of the exported year are missing their details. */
internal fun missingDetailsSheetState(
    onExportAnyway: () -> Unit,
    onCancel: () -> Unit,
) = ZashiConfirmationState(
    icon = R.drawable.ic_reset_zashi_warning,
    title = stringRes(R.string.taxExport_missingDetails_title),
    message = stringRes(R.string.taxExport_missingDetails_message),
    primaryAction =
        ButtonState(
            text = stringRes(R.string.taxExport_missingDetails_exportAnyway),
            style = ButtonStyle.DESTRUCTIVE1,
            onClick = onExportAnyway,
        ),
    secondaryAction =
        ButtonState(
            text = stringRes(R.string.general_cancel),
            style = ButtonStyle.PRIMARY,
            onClick = onCancel,
        ),
    back = BackNavigation.PredictiveBack(onCancel),
)
