package co.electriccoin.zcash.ui.screen.tpqmigration.editamount

import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ChipButtonState
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.component.NumberTextFieldInnerState
import co.electriccoin.zcash.ui.design.component.NumberTextFieldState
import co.electriccoin.zcash.ui.design.component.SendMaxChipState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.pqmigration.R as TPQR
import co.electriccoin.zcash.ui.R as UiR

/**
 * Edit Amount drawer: how much to move from each shielded pool. Pools without funds are not shown at all, and the
 * pool chips only appear when at least two pools hold funds. [closeButton] calls the onBack of [back].
 */
data class TPQMigrationEditAmountState(
    val closeButton: IconButtonState,
    val title: StringResource,
    val subtitle: StringResource,
    /** One chip per pool holding funds; empty when only one pool does. */
    val pools: List<ChipPoolState>,
    val pool: PoolCardState?,
    val moving: StringResource,
    /** "Use Full Balance": shown while less than the whole shielded balance moves. */
    val useFullBalanceButton: ButtonState?,
    /**
     * "Minimum to move is X ZEC", in the error colour as the last line of the pool card, with the ZEC field outlined in
     * red ([PoolCardState.zecField]): shown while the shielded amount is below the
     * minimum of the amounts being moved, which also disables Done. Hidden while that minimum is unknown, while the
     * visible pool's amount is invalid (above its balance or empty: its own error already shows) and while no pool is
     * ticked (iOS parity); Done stays disabled either way.
     * An invalid amount on a pool behind another chip has no marker on screen, so it does not hide the minimum; it
     * still disables Done.
     */
    val minimumError: StringResource?,
    /**
     * The SDK refuses the amounts being moved as too large for one transaction: shown in the place of the minimum,
     * with the same hiding rule, and Done is disabled.
     */
    val tooLargeError: StringResource?,
    /** What moving this pool does to its privacy, in red above the buttons; Orchard adds a Move to Ironwood button. */
    val warning: WarningState?,
    val doneButton: ButtonState,
    override val back: BackNavigation,
) : ModalBottomSheetState {
    data class ChipPoolState(
        val chip: ChipButtonState,
        val isSelected: Boolean,
    )

    data class WarningState(
        val text: StringResource,
        /** "Move to Ironwood", above Done: only on the Orchard warning. */
        val button: ButtonState?,
        val icon: ImageResource.ByDrawable,
    )

    /**
     * The card of the pool being edited: header with its checkbox, then the amount in ZEC and in fiat. Tapping the
     * header toggles [isIncluded].
     */
    data class PoolCardState(
        val name: StringResource,
        val spendable: StringResource,
        /** The typed amount is above the spendable balance: the spendable line turns red. */
        val isError: Boolean,
        val isIncluded: Boolean,
        val onIncludedClick: () -> Unit,
        val amountLabel: StringResource,
        val maxChip: SendMaxChipState,
        val zecField: NumberTextFieldState,
        /** Always shown; empty and disabled while no USD price is known. */
        val fiatField: NumberTextFieldState,
        val fiatSymbol: StringResource,
        val icon: ImageResource.ByDrawable,
        val zecPrefixIcon: ImageResource.ByDrawable,
        val convertIcon: ImageResource.ByDrawable,
    )

    companion object {
        val preview = preview(isTwoPools = true)

        val previewSinglePool = preview(isTwoPools = false)

        /** The amount is above the spendable balance: red outline and spendable line, Done disabled. */
        val previewError = preview(isTwoPools = true, isError = true)

        /** The shielded amount is below the movable threshold: the minimum line shows and Done is disabled. */
        val previewBelowMinimum = preview(isTwoPools = false, isBelowMinimum = true)

        /** The amounts being moved are too large for one transaction: the red line shows and Done is disabled. */
        val previewTooLarge = preview(isTwoPools = true, isTooLarge = true)

        @Suppress("LongParameterList")
        fun create(
            isSinglePool: Boolean,
            pools: List<ChipPoolState>,
            pool: PoolCardState?,
            moving: StringResource,
            useFullBalanceButton: ButtonState?,
            minimumError: StringResource?,
            tooLargeError: StringResource?,
            warning: WarningState?,
            isDoneEnabled: Boolean,
            onDoneClick: () -> Unit,
            back: BackNavigation,
        ) = TPQMigrationEditAmountState(
            closeButton = IconButtonState(TPQR.drawable.ic_pq_close, onClick = back.onBack),
            title = stringRes(R.string.pqMigration_editAmount_title),
            subtitle =
                stringRes(
                    if (isSinglePool) {
                        R.string.pqMigration_editAmount_subtitleSingle
                    } else {
                        R.string.pqMigration_editAmount_subtitle
                    }
                ),
            pools = pools,
            pool = pool,
            moving = moving,
            useFullBalanceButton = useFullBalanceButton,
            minimumError = minimumError,
            tooLargeError = tooLargeError,
            warning = warning,
            doneButton =
                ButtonState(
                    text = stringRes(R.string.pqMigration_editAmount_done),
                    style = ButtonStyle.PRIMARY,
                    isEnabled = isDoneEnabled,
                    onClick = onDoneClick
                ),
            back = back
        )

        private fun preview(
            isTwoPools: Boolean,
            isError: Boolean = false,
            isBelowMinimum: Boolean = false,
            isTooLarge: Boolean = false
        ) =
            create(
                isSinglePool = !isTwoPools,
                pools =
                    if (isTwoPools) {
                        listOf(
                            ChipPoolState(ChipButtonState(stringRes("Orchard"), onClick = {}), isSelected = true),
                            ChipPoolState(ChipButtonState(stringRes("Ironwood"), onClick = {}), isSelected = false),
                        )
                    } else {
                        emptyList()
                    },
                pool =
                    PoolCardState(
                        name = stringRes("Orchard"),
                        spendable = stringRes("3.100 ZEC spendable"),
                        isError = isError,
                        isIncluded = true,
                        onIncludedClick = {},
                        amountLabel = stringRes("Amount"),
                        maxChip = SendMaxChipState(isEnabled = true, onClick = {}),
                        zecField =
                            NumberTextFieldState(
                                innerState = NumberTextFieldInnerState(),
                                explicitError = stringRes("").takeIf { isError },
                                onValueChange = {}
                            ),
                        fiatField = NumberTextFieldState(innerState = NumberTextFieldInnerState(), onValueChange = {}),
                        fiatSymbol = stringRes("$"),
                        icon = ImageResource.ByDrawable(UiR.drawable.ic_shield_tick),
                        zecPrefixIcon = ImageResource.ByDrawable(UiR.drawable.ic_send_zashi),
                        convertIcon = ImageResource.ByDrawable(UiR.drawable.ic_send_convert),
                    ),
                moving = stringRes(if (isBelowMinimum) "Moving 0.0001 of 3.100 ZEC" else "Moving 4.500 of 8.000 ZEC"),
                useFullBalanceButton =
                    ButtonState(stringRes("Use Full Balance")).takeIf { isTwoPools || isBelowMinimum },
                minimumError = stringRes("Minimum to move is 0.00055 ZEC").takeIf { isBelowMinimum },
                tooLargeError = stringRes("This amount is too large to move in one transaction.").takeIf { isTooLarge },
                warning =
                    WarningState(
                        text = stringRes("Orchard funds aren't quantum recoverable. Migrate to Ironwood instead."),
                        button =
                            ButtonState(stringRes("Move to Ironwood"), style = ButtonStyle.SECONDARY, onClick = {}),
                        icon = ImageResource.ByDrawable(UiR.drawable.ic_warning_triangle),
                    ),
                isDoneEnabled = !isError && !isBelowMinimum && !isTooLarge,
                onDoneClick = {},
                back = BackNavigation.PredictiveBack {}
            )
    }
}
