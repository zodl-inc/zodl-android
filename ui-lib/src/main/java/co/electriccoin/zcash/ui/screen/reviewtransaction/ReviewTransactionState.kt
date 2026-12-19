package co.electriccoin.zcash.ui.screen.reviewtransaction

import androidx.annotation.DrawableRes
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.CheckboxState
import co.electriccoin.zcash.ui.design.component.ChipButtonState
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.component.SwapQuoteHeaderState
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.asPrivacySensitive
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.R as DesignR

data class ReviewTransactionState(
    val title: StringResource,
    val items: List<ReviewTransactionItemState>,
    val primaryButton: ButtonState,
    val back: BackNavigation,
    // Non-null while the Orchard-spend warning sheet is shown on entry (spec §8 bottom sheet):
    // the send would spend Orchard notes before migration, leaking the amount at the turnstile.
    val orchardWarningSheet: ZashiConfirmationState? = null,
    /** Only the PQ migration review sets this: app bar title, help button and heading. */
    val header: ReviewHeaderState? = null,
    /** Only the PQ migration review sets these: items pinned above the primary button. */
    val pinnedItems: List<ReviewTransactionItemState> = emptyList(),
) {
    companion object {
        val previewTPQMigration =
            createTPQMigration(
                shieldedMoved = Zatoshi(PREVIEW_SHIELDED_MOVED),
                transparentMoved = Zatoshi(PREVIEW_TRANSPARENT_MOVED),
                fee = Zatoshi(PREVIEW_FEE),
                amountReceived = Zatoshi(PREVIEW_SHIELDED_MOVED + PREVIEW_TRANSPARENT_MOVED - PREVIEW_FEE),
                isAcknowledged = false,
                onHelp = {},
                onAcknowledge = {},
                onConfirm = {},
                back = BackNavigation.BackHandler {},
            )

        /**
         * The review of a move to the PQ transparent address: the funds moved from the shielded and the transparent
         * pools (a pool that gives nothing has no row), the fee and what arrives, and the acknowledgement that enables
         * Move.
         */
        @Suppress("LongParameterList")
        fun createTPQMigration(
            shieldedMoved: Zatoshi,
            transparentMoved: Zatoshi,
            fee: Zatoshi,
            amountReceived: Zatoshi,
            isAcknowledged: Boolean,
            onHelp: () -> Unit,
            onAcknowledge: () -> Unit,
            onConfirm: () -> Unit,
            back: BackNavigation,
        ) = ReviewTransactionState(
            title = stringRes(DesignR.string.pqMigration_review_title),
            header =
                ReviewHeaderState(
                    appBarTitle = stringRes(DesignR.string.pqMigration_selectFunds_appBarTitle),
                    heading = stringRes(DesignR.string.pqMigration_review_title),
                    subheading = stringRes(DesignR.string.pqMigration_review_subtitle),
                    helpButton = IconButtonState(R.drawable.ic_help, onClick = onHelp)
                ),
            items =
                listOfNotNull(
                    SummaryRowState(
                        label = stringRes(DesignR.string.pqMigration_review_fromShielded),
                        value = stringRes(shieldedMoved).asPrivacySensitive(),
                        icon = ImageResource.ByDrawable(R.drawable.ic_shield_tick)
                    ).takeIf { shieldedMoved.value > 0 },
                    SummaryRowState(
                        label = stringRes(DesignR.string.pqMigration_review_fromTransparent),
                        value = stringRes(transparentMoved).asPrivacySensitive(),
                        icon = ImageResource.ByDrawable(R.drawable.ic_shield_off)
                    ).takeIf { transparentMoved.value > 0 },
                    SummaryRowState(
                        label = stringRes(DesignR.string.pqMigration_selectFunds_sendTo),
                        value = stringRes(DesignR.string.pqMigration_review_yourAddress)
                    ),
                    SummaryRowState(
                        label = stringRes(DesignR.string.pqMigration_review_fee),
                        value = stringRes(fee).asPrivacySensitive()
                    ),
                    DividerState,
                    SummaryRowState(
                        label = stringRes(DesignR.string.pqMigration_review_receive),
                        value = stringRes(amountReceived).asPrivacySensitive()
                    ),
                ),
            pinnedItems =
                listOf(
                    AcknowledgementState(
                        CheckboxState(
                            title = stringRes(DesignR.string.pqMigration_review_acknowledge),
                            isChecked = isAcknowledged,
                            onClick = onAcknowledge
                        )
                    )
                ),
            primaryButton =
                ButtonState(
                    text =
                        stringRes(
                            DesignR.string.pqMigration_review_move,
                            stringRes(amountReceived).asPrivacySensitive()
                        ),
                    style = ButtonStyle.PRIMARY,
                    isEnabled = isAcknowledged,
                    onClick = onConfirm
                ),
            back = back,
        )
    }
}

private const val PREVIEW_SHIELDED_MOVED = 150_000_000L
private const val PREVIEW_TRANSPARENT_MOVED = 25_000_000L
private const val PREVIEW_FEE = 55_000L

/** Header of a review that renders like the Quantum Safe design: app bar title, "?" and a heading under the bar. */
data class ReviewHeaderState(
    val appBarTitle: StringResource,
    val heading: StringResource,
    val subheading: StringResource,
    val helpButton: IconButtonState,
)

/** A plain "label ... value" row, with an optional icon before the value. */
data class SummaryRowState(
    val label: StringResource,
    val value: StringResource,
    val icon: ImageResource.ByDrawable? = null,
) : ReviewTransactionItemState

sealed interface ReviewTransactionItemState

data class AmountState(
    val title: StringResource?,
    val amount: Zatoshi,
    val exchangeRate: ExchangeRateState,
) : ReviewTransactionItemState

data class ExactOutputQuoteState(
    val state: SwapQuoteHeaderState
) : ReviewTransactionItemState

data class ReceiverState(
    val title: StringResource,
    val name: StringResource?,
    val address: StyledStringResource,
) : ReviewTransactionItemState

data class ReceiverExpandedState(
    val title: StringResource,
    val name: StringResource?,
    val address: StyledStringResource,
    val showButton: ChipButtonState,
    val saveButton: ChipButtonState?
) : ReviewTransactionItemState

/** The account sending, with its [icon] in its colour. */
data class SenderState(
    val title: StringResource,
    val icon: ImageResource,
    val name: StringResource
) : ReviewTransactionItemState

data class FinancialInfoState(
    val title: StringResource,
    val amount: Zatoshi,
) : ReviewTransactionItemState

data class SimpleListItemState(
    val title: StyledStringResource,
    val text: StyledStringResource,
    val subtext: StyledStringResource?
) : ReviewTransactionItemState

data class MessageState(
    val title: StringResource,
    val message: StringResource
) : ReviewTransactionItemState

data class MessagePlaceholderState(
    @field:DrawableRes val icon: Int,
    val title: StringResource,
    val message: StringResource,
) : ReviewTransactionItemState

// Spec §8 "Orchard Privacy Warning on Regular Send": shown when Proposal.usesOrchardInputs() is
// true — see ReviewTransactionVM.createState(). Distinct from the migration flow's own
// PrivacyDisclaimerCard usages (MigrationSetupScreen/MigrationCompleteScreen) despite sharing that
// same Composable — this one is scoped entirely to the ordinary, non-migration send flow.
data class OrchardPrivacyWarningState(
    val title: String,
    val body: String,
) : ReviewTransactionItemState

/** An acknowledgement the user has to tick before the primary button works (e.g. the PQ migration review). */
data class AcknowledgementState(
    val checkbox: CheckboxState,
) : ReviewTransactionItemState

data object DividerState : ReviewTransactionItemState
