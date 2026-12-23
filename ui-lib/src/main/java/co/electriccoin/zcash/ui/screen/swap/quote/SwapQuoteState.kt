package co.electriccoin.zcash.ui.screen.swap.quote

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.component.SwapTokenAmountState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByAddress
import co.electriccoin.zcash.ui.design.util.stringResByDynamicCurrencyNumber
import co.electriccoin.zcash.ui.design.util.withStyle

internal sealed interface SwapQuoteState : ModalBottomSheetState {
    /**
     * @param providerIcon the logo of the provider that quoted the swap, drawn beside the title; null for a CrossPay
     * payment, which carries no provider branding.
     */
    data class Success(
        val title: StringResource,
        val providerIcon: ImageResource?,
        val rotateIcon: Boolean,
        val from: SwapTokenAmountState,
        val to: SwapTokenAmountState,
        val items: List<SwapQuoteInfoItem>,
        val amount: SwapQuoteInfoItem,
        val primaryButton: ButtonState,
        val infoText: StringResource?,
        /** The Breakdown and Comparison tabs; null hides the tabs and shows the breakdown alone. */
        val comparison: SwapQuoteComparisonState? = null,
        override val back: BackNavigation,
    ) : SwapQuoteState

    data class Error(
        val icon: ImageResource,
        val title: StringResource,
        val subtitle: StringResource,
        val negativeButton: ButtonState,
        val positiveButton: ButtonState,
        override val back: BackNavigation,
    ) : SwapQuoteState

    @Suppress("MagicNumber")
    companion object {
        val preview: Success = preview(comparison = null)

        /** A CrossPay payment quote: the Pay title, no provider logo and no comparison. */
        val previewPay: Success =
            preview(comparison = null).copy(
                title = stringRes("Pay now"),
                providerIcon = null,
                rotateIcon = true,
                infoText = null
            )

        /** A quote offered by NEAR, Maya and Flashnet, with the Breakdown and Comparison tabs. */
        val previewComparison: Success =
            preview(
                comparison =
                    SwapQuoteComparisonState(
                        breakdownTab = stringRes(R.string.swapAndPay_breakdown),
                        comparisonTab = stringRes(R.string.swapAndPay_comparison),
                        providerHeader = stringRes(R.string.swapAndPay_provider),
                        amountHeader = stringRes(R.string.swapAndPay_youGet),
                        rows =
                            listOf(
                                previewProviderRow(
                                    provider = SwapProvider.NEAR,
                                    icon = R.drawable.ic_provider_near,
                                    name = R.string.swapAndPay_providerNear,
                                    amount = "0.00731",
                                    isSelected = true
                                ),
                                previewProviderRow(
                                    provider = SwapProvider.MAYA,
                                    icon = R.drawable.ic_provider_maya,
                                    name = R.string.swapAndPay_providerMaya,
                                    amount = "0.00728",
                                    isSelected = false
                                ),
                                previewProviderRow(
                                    provider = SwapProvider.FLASHNET,
                                    icon = R.drawable.ic_provider_flashnet,
                                    name = R.string.swapAndPay_providerFlashnet,
                                    amount = "0.00725",
                                    isSelected = false
                                ),
                            ),
                    )
            )

        val previewError: Error =
            Error(
                icon = imageRes(R.drawable.ic_zec_round_full),
                title = stringRes("Title"),
                subtitle = stringRes("Subtitle"),
                negativeButton = ButtonState(text = stringRes("Negative"), onClick = {}),
                positiveButton = ButtonState(text = stringRes("Positive"), onClick = {}),
                back = BackNavigation.PredictiveBack {}
            )

        private fun preview(comparison: SwapQuoteComparisonState?) =
            Success(
                from =
                    SwapTokenAmountState(
                        bigIcon = imageRes(R.drawable.ic_zec_round_full),
                        smallIcon = imageRes(co.electriccoin.zcash.ui.design.R.drawable.ic_zec_shielded),
                        amount = stringRes("0.0000004214"),
                        fiatAmount = stringResByDynamicCurrencyNumber(21312, "$"),
                        chain = stringRes("Chain"),
                        token = stringRes("Token")
                    ),
                to =
                    SwapTokenAmountState(
                        bigIcon = imageRes(co.electriccoin.zcash.ui.design.R.drawable.ic_token_btc),
                        smallIcon = imageRes(co.electriccoin.zcash.ui.design.R.drawable.ic_token_btc),
                        amount = stringRes("0.0000004214"),
                        fiatAmount = stringResByDynamicCurrencyNumber(21312, "$"),
                        chain = stringRes("Chain"),
                        token = stringRes("Token")
                    ),
                items =
                    listOf(
                        SwapQuoteInfoItem(
                            description = stringRes("Pay from"),
                            title = stringRes("Zodl").withStyle(),
                            subtitle = null
                        ),
                        SwapQuoteInfoItem(
                            description = stringRes("Pay to"),
                            title = stringResByAddress("Asdwae12easdasd"),
                            subtitle = null
                        ),
                        SwapQuoteInfoItem(
                            description = stringRes("ZEC transaction fee"),
                            title = stringRes(Zatoshi(1231234)).withStyle(),
                            subtitle = null
                        ),
                        SwapQuoteInfoItem(
                            description = stringRes("Max slippage 1%"),
                            title = stringRes(Zatoshi(1231234)).withStyle(),
                            subtitle = stringResByDynamicCurrencyNumber(23, "$").withStyle()
                        )
                    ),
                amount =
                    SwapQuoteInfoItem(
                        description = stringRes("Total amount"),
                        title = stringRes(Zatoshi(123213)).withStyle(),
                        subtitle = stringResByDynamicCurrencyNumber(12312, "$").withStyle()
                    ),
                primaryButton = ButtonState(text = stringRes("Confirm"), onClick = {}),
                back = BackNavigation.PredictiveBack {},
                rotateIcon = false,
                providerIcon = imageRes(R.drawable.ic_provider_near),
                infoText = stringRes("Total amount includes max slippage of 0.5%."),
                title = stringRes("Swap"),
                comparison = comparison
            )

        private fun previewProviderRow(
            provider: SwapProvider,
            icon: Int,
            name: Int,
            amount: String,
            isSelected: Boolean
        ) = SwapProviderQuoteState(
            provider = provider,
            icon = imageRes(icon),
            name = stringRes(name),
            amount = stringResByDynamicCurrencyNumber(amount.toBigDecimal(), "BTC"),
            fiatAmount = stringResByDynamicCurrencyNumber(amount.toBigDecimal() * 100_000.toBigDecimal(), "$"),
            isSelected = isSelected,
            onClick = {}
        )
    }
}

data class SwapQuoteInfoItem(
    val description: StringResource,
    val title: StyledStringResource,
    val subtitle: StyledStringResource? = null,
)

/**
 * The Breakdown/Comparison tabs of a quote offered by several providers (MOB-1396): the tab and column labels and
 * one row per provider's quote.
 */
data class SwapQuoteComparisonState(
    val breakdownTab: StringResource,
    val comparisonTab: StringResource,
    val providerHeader: StringResource,
    val amountHeader: StringResource,
    val rows: List<SwapProviderQuoteState>,
)

/** A single provider's quote shown as a selectable row in the Comparison tab (MOB-1396). */
data class SwapProviderQuoteState(
    val provider: SwapProvider,
    val icon: ImageResource,
    val name: StringResource,
    val amount: StringResource,
    val fiatAmount: StringResource,
    val isSelected: Boolean,
    val onClick: () -> Unit,
)
