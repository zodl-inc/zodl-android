package co.electriccoin.zcash.ui.screen.balances.breakdown

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StringResourceColor
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.StyledStringStyle
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.withStyle
import co.electriccoin.zcash.ui.design.R as DesignR

data class BalanceBreakdownState(
    val title: StringResource,
    val subtitle: StringResource,
    val total: BalanceBreakdownItemState,
    val pools: List<BalanceBreakdownItemState>,
    /** The PQ Transparent tile, with its own Move Funds button while anything is left to move. */
    val tpqPool: BalanceBreakdownItemState? = null,
    val positive: ButtonState,
    override val back: BackNavigation,
) : ModalBottomSheetState {
    companion object {
        val preview = preview(hasFiat = true)

        val previewNoFiat = preview(hasFiat = false)

        /** With the PQ Transparent tile at zero and its Move Funds button, so the empty pools show dimmed. */
        val previewTPQ = preview(hasFiat = true, hasTPQTile = true)

        /** The sheet of [total], the [pools] and the optional [tpqPool] tile; Dismiss and back both run [back]. */
        fun create(
            total: BalanceBreakdownItemState,
            pools: List<BalanceBreakdownItemState>,
            tpqPool: BalanceBreakdownItemState?,
            back: BackNavigation,
        ) = BalanceBreakdownState(
            title = stringRes(R.string.balance_breakdown_title),
            subtitle = stringRes(R.string.balance_breakdown_subtitle),
            total = total,
            pools = pools,
            tpqPool = tpqPool,
            positive =
                ButtonState(
                    text = stringRes(DesignR.string.general_dismiss),
                    style = ButtonStyle.SECONDARY,
                    onClick = back.onBack
                ),
            back = back,
        )

        private fun preview(
            hasFiat: Boolean,
            hasTPQTile: Boolean = false
        ): BalanceBreakdownState {
            fun item(
                titleRes: Int,
                zatoshi: Long,
                fiat: String
            ) = BalanceBreakdownItemState.create(
                title = stringRes(titleRes),
                amount = Zatoshi(zatoshi),
                fiat = stringRes(fiat).takeIf { hasFiat },
                isAmountDimmed = hasTPQTile && zatoshi == 0L
            )
            val sapling = if (hasTPQTile) 0L else PREVIEW_SAPLING
            val transparent = if (hasTPQTile) 0L else PREVIEW_TRANSPARENT
            return create(
                total = item(R.string.balance_breakdown_total, PREVIEW_TOTAL, "$4,906.32"),
                pools =
                    listOf(
                        item(R.string.balance_breakdown_pool_ironwood, PREVIEW_IRONWOOD, "$1,971.64"),
                        item(R.string.balance_breakdown_pool_orchard, PREVIEW_ORCHARD, "$1,502.48"),
                        item(R.string.balance_breakdown_pool_sapling, sapling, "$1,363.38"),
                        item(R.string.balance_breakdown_pool_transparent, transparent, "$68.82"),
                    ),
                tpqPool =
                    BalanceBreakdownItemState
                        .create(
                            title = stringRes(R.string.pqMigration_balances_pool),
                            amount = Zatoshi(0L),
                            fiat = stringRes("$0.00").takeIf { hasFiat },
                            isAmountDimmed = true,
                            action = ButtonState(text = stringRes(R.string.pqMigration_balances_moveHere))
                        ).takeIf { hasTPQTile },
                back = BackNavigation.PredictiveBack {},
            )
        }
    }
}

private const val PREVIEW_TOTAL = 1_012_300_000L
private const val PREVIEW_IRONWOOD = 406_800_000L
private const val PREVIEW_ORCHARD = 310_000_000L
private const val PREVIEW_SAPLING = 281_300_000L
private const val PREVIEW_TRANSPARENT = 14_200_000L

data class BalanceBreakdownItemState(
    val title: StringResource,
    /**
     * The amount in ZEC, in the label colour for a pool that holds nothing. While balances are hidden the placeholder
     * shows in its own colour, so it never reveals which pools are empty.
     */
    val amount: StyledStringResource,
    /** Fiat equivalent; `null` when currency conversion is disabled or unavailable. */
    val fiat: StringResource?,
    /** A button at the end of the card, such as Move Funds on the PQ Transparent tile. */
    val action: ButtonState? = null,
) {
    companion object {
        /** A card of [amount] in ZEC, dimmed to the label colour when [isAmountDimmed]. */
        fun create(
            title: StringResource,
            amount: Zatoshi,
            fiat: StringResource?,
            isAmountDimmed: Boolean = false,
            action: ButtonState? = null,
        ) = BalanceBreakdownItemState(
            title = title,
            amount =
                stringRes(amount) withStyle
                    StyledStringStyle(
                        color = if (isAmountDimmed) StringResourceColor.TERTIARY else StringResourceColor.PRIMARY
                    ),
            fiat = fiat,
            action = action,
        )
    }
}
