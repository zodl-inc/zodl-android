package co.electriccoin.zcash.ui.screen.transactionprogress

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.MaxTooManyNotesSheetState
import co.electriccoin.zcash.ui.design.component.QuantumSafeMedallionStyle
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.asPrivacySensitive
import co.electriccoin.zcash.ui.design.util.loadingImageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByDateTime
import co.electriccoin.zcash.ui.design.util.withStyle
import java.time.ZonedDateTime
import co.electriccoin.zcash.ui.design.R as DesignR

data class TransactionProgressState(
    val background: Background?,
    val image: ImageResource,
    val title: StringResource,
    val subtitle: StyledStringResource,
    val middleButton: ButtonState?,
    val primaryButton: ButtonState?,
    val secondaryButton: ButtonState?,
    val back: BackNavigation,
    val transactionIds: List<StringResource>? = null,
    val showAppBar: Boolean = false,
    val sheet: MaxTooManyNotesSheetState? = null,
    /**
     * Only the PQ migration success sets this: the small label, big amount and card of detail rows that replace the
     * title and subtitle. Every other progress screen keeps its title and subtitle.
     */
    val receipt: TransactionReceiptState? = null,
    /**
     * Only the PQ migration's Moving screen sets this: its content is centered in the screen like the design, instead
     * of starting at the 45% line the other progress screens use.
     */
    val isContentCentered: Boolean = false,
    /**
     * Only the PQ migration's Moving and Moved screens set this: the Quantum Safe animation shown instead of [image].
     */
    val medallion: QuantumSafeMedallionStyle? = null,
) {
    enum class Background { SUCCESS, PENDING, ERROR }

    companion object {
        val previewTPQMigrationSuccess =
            createTPQMigrationSuccess(
                amountReceived = Zatoshi(PREVIEW_AMOUNT_RECEIVED),
                fee = Zatoshi(PREVIEW_FEE),
                time = ZonedDateTime.parse(PREVIEW_TIME),
                back = BackNavigation.BackHandler {},
                onViewBalances = {},
            )

        /**
         * The Quantum Safe migration's success: a receipt with [amountReceived], the [fee] and the [time], and View
         * Balances. Built apart from [TransactionProgressVM] so the shared screen only differs by type in its state,
         * not in its logic.
         */
        fun createTPQMigrationSuccess(
            amountReceived: Zatoshi,
            fee: Zatoshi,
            time: ZonedDateTime,
            back: BackNavigation,
            onViewBalances: () -> Unit,
        ) = TransactionProgressState(
            back = back,
            background = null,
            image = loadingImageRes(),
            medallion = QuantumSafeMedallionStyle.MOVED,
            title = stringRes(""),
            subtitle = stringRes("").withStyle(),
            middleButton = null,
            secondaryButton =
                ButtonState(
                    text = stringRes(DesignR.string.pqMigration_success_viewBalances),
                    style = ButtonStyle.SECONDARY,
                    onClick = onViewBalances
                ),
            primaryButton =
                ButtonState(
                    text = stringRes(DesignR.string.pqMigration_progress_done),
                    style = ButtonStyle.PRIMARY,
                    onClick = back.onBack
                ),
            receipt =
                TransactionReceiptState(
                    label = stringRes(DesignR.string.pqMigration_success_title),
                    amount = amountReceived,
                    rows =
                        listOf(
                            stringRes(DesignR.string.pqMigration_success_to) to
                                stringRes(DesignR.string.pqMigration_selectFunds_quantumSafeAddress),
                            stringRes(DesignR.string.pqMigration_review_fee) to stringRes(fee).asPrivacySensitive(),
                            stringRes(DesignR.string.pqMigration_success_time) to
                                stringResByDateTime(time, useFullFormat = true)
                        )
                )
        )
    }
}

private const val PREVIEW_AMOUNT_RECEIVED = 174_945_000L
private const val PREVIEW_FEE = 55_000L
private const val PREVIEW_TIME = "2026-12-18T10:00:00Z"

/** A finished transaction as a receipt: [label] over a big [amount] and a card of [rows] (label to value). */
data class TransactionReceiptState(
    val label: StringResource,
    val amount: Zatoshi,
    val rows: List<Pair<StringResource, StringResource>>,
)
