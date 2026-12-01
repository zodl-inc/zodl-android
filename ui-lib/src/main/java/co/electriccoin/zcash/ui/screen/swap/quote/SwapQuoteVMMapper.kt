package co.electriccoin.zcash.ui.screen.swap.quote

import cash.z.ecc.android.sdk.ext.convertZecToZatoshi
import cash.z.ecc.android.sdk.model.FiatCurrency
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_INPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_OUTPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.FLEX_INPUT
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.isZCashAsset
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.SwapTokenAmountState
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByAddress
import co.electriccoin.zcash.ui.design.util.stringResByDynamicCurrencyNumber
import co.electriccoin.zcash.ui.design.util.stringResByDynamicNumber
import co.electriccoin.zcash.ui.design.util.stringResByNumber
import co.electriccoin.zcash.ui.design.util.withStyle
import co.electriccoin.zcash.ui.screen.swap.icon
import co.electriccoin.zcash.ui.screen.transactiondetail.swapQuoteChainIcon
import co.electriccoin.zcash.ui.screen.transactiondetail.swapQuoteTokenIcon
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

internal class SwapQuoteVMMapper {
    @Suppress("UseCheckOrError")
    fun createState(
        state: SwapQuoteInternalState,
        successQuotes: List<SwapQuote>,
        onBack: () -> Unit,
        onSubmitQuoteClick: () -> Unit,
        onNavigateToOnRampSwap: () -> Unit,
        onSelectProvider: (SwapProvider) -> Unit,
    ): SwapQuoteState.Success =
        with(state) {
            return SwapQuoteState.Success(
                title =
                    when {
                        quote.destinationAsset.isZCashAsset -> stringRes(R.string.swapToZec_review)
                        quote.mode in listOf(EXACT_INPUT, FLEX_INPUT) -> stringRes(R.string.swapAndPay_swapNow)
                        quote.mode == EXACT_OUTPUT -> stringRes(R.string.swapAndPay_payNow)
                        else -> throw IllegalStateException("Unknown swap mode")
                    },
                providerIcon = quote.provider.icon().takeIf { quote.mode != EXACT_OUTPUT },
                rotateIcon = quote.mode == EXACT_OUTPUT,
                from = createFromState(),
                to = createToState(),
                items = createItems(),
                amount = createTotalAmountState(),
                comparison = createComparison(successQuotes, quote.provider, onSelectProvider),
                onBack = onBack,
                infoText = createInfoText(),
                primaryButton =
                    ButtonState(
                        text = stringRes(co.electriccoin.zcash.ui.design.R.string.general_confirm),
                        isEnabled = isConfirmable || isSwitchingProvider,
                        isLoading = !isConfirmable && !isSwitchingProvider,
                        onClick = {
                            if (quote.destinationAsset.isZCashAsset) {
                                onNavigateToOnRampSwap()
                            } else {
                                onSubmitQuoteClick()
                            }
                        }
                    )
            )
        }

    @Suppress("MagicNumber")
    private fun SwapQuoteInternalState.createInfoText(): StringResource? {
        if (quote.mode == EXACT_OUTPUT) return null
        val slippageUsd = quote.amountOutUsd.multiply(quote.slippage.divide(BigDecimal(100)))
        return stringRes(
            R.string.swapAndPay_swapQuoteSlippageWarn,
            stringResByDynamicCurrencyNumber(slippageUsd, FiatCurrency.USD.symbol),
            stringResByNumber(quote.slippage, minDecimals = 0) + stringRes("%")
        )
    }

    @Suppress("MagicNumber")
    private fun SwapQuoteInternalState.createItems(): List<SwapQuoteInfoItem> =
        listOfNotNull(
            SwapQuoteInfoItem(
                description =
                    when (quote.mode) {
                        EXACT_INPUT, FLEX_INPUT -> stringRes(R.string.swapAndPay_swapFrom)
                        EXACT_OUTPUT -> stringRes(R.string.swapAndPay_payFrom)
                    },
                title = account.name.withStyle(),
                subtitle = null
            ).takeIf { !quote.destinationAsset.isZCashAsset },
            SwapQuoteInfoItem(
                description =
                    when (quote.mode) {
                        EXACT_INPUT, FLEX_INPUT -> stringRes(R.string.swapAndPay_swapTo)
                        EXACT_OUTPUT -> stringRes(R.string.swapAndPay_payTo)
                    },
                title = stringResByAddress(quote.destinationAddress.address),
                subtitle = null
            ).takeIf { !quote.destinationAsset.isZCashAsset },
            SwapQuoteInfoItem(
                description = stringRes(R.string.swapAndPay_totalFees),
                title =
                    if (quote.destinationAsset.isZCashAsset) {
                        stringResByDynamicCurrencyNumber(totalFees, quote.originAsset.tokenTicker)
                    } else {
                        stringRes(totalFeesZatoshi)
                    }.withStyle(),
                subtitle =
                    stringResByDynamicCurrencyNumber(totalFeesUsd, FiatCurrency.USD.symbol)
                        .takeIf {
                            quote.mode == EXACT_OUTPUT
                        }?.withStyle()
            ),
            if (quote.mode == EXACT_OUTPUT) {
                val slippage = quote.slippage.divide(BigDecimal("100"))
                val slippageUsd = quote.amountOutUsd.multiply(slippage)
                val slippageZatoshi =
                    quote.amountInFormatted
                        .multiply(
                            slippage,
                            MathContext.DECIMAL128
                        ).convertZecToZatoshi()

                SwapQuoteInfoItem(
                    description =
                        stringRes(
                            R.string.swapAndPay_maxSlippage,
                            stringResByNumber(quote.slippage, minDecimals = 0) + stringRes("%")
                        ),
                    title = stringRes(slippageZatoshi).withStyle(),
                    subtitle =
                        stringResByDynamicCurrencyNumber(slippageUsd, FiatCurrency.USD.symbol).withStyle()
                )
            } else {
                null
            }
        )

    private fun SwapQuoteInternalState.createTotalAmountState(): SwapQuoteInfoItem =
        SwapQuoteInfoItem(
            description = stringRes(R.string.swapAndPay_totalAmount),
            title = stringResByDynamicCurrencyNumber(total, quote.originAsset.tokenTicker).withStyle(),
            subtitle = stringResByDynamicCurrencyNumber(totalUsd, FiatCurrency.USD.symbol).withStyle()
        )

    private fun SwapQuoteInternalState.createFromState(): SwapTokenAmountState =
        SwapTokenAmountState(
            bigIcon = quote.originAsset.swapQuoteTokenIcon(),
            smallIcon = quote.originAsset.swapQuoteChainIcon(isShielded = true),
            amount = stringResByDynamicNumber(quote.amountInFormatted),
            fiatAmount = stringResByDynamicCurrencyNumber(quote.amountInUsd, FiatCurrency.USD.symbol),
            token = stringRes(quote.originAsset.tokenTicker),
            chain = quote.originAsset.chainName
        )

    private fun SwapQuoteInternalState.createToState(): SwapTokenAmountState =
        SwapTokenAmountState(
            bigIcon = quote.destinationAsset.swapQuoteTokenIcon(),
            smallIcon = quote.destinationAsset.swapQuoteChainIcon(isShielded = true),
            amount =
                stringResByDynamicNumber(
                    quote.amountOutFormatted.setScale(quote.destinationAsset.decimals, RoundingMode.DOWN),
                ),
            fiatAmount = stringResByDynamicCurrencyNumber(quote.amountOutUsd, FiatCurrency.USD.symbol),
            token = stringRes(quote.destinationAsset.tokenTicker),
            chain = quote.destinationAsset.chainName
        )

    /**
     * The comparison tabs, with one row per provider that returned a quote, the best "You get" first and NEAR first
     * on a tie; null for a single quote. The order ignores the selection, so a tap never moves the rows.
     */
    private fun createComparison(
        quotes: List<SwapQuote>,
        selectedProvider: SwapProvider,
        onSelectProvider: (SwapProvider) -> Unit
    ): SwapQuoteComparisonState? {
        if (quotes.size < 2) return null
        return SwapQuoteComparisonState(
            breakdownTab = stringRes(R.string.swapAndPay_breakdown),
            comparisonTab = stringRes(R.string.swapAndPay_comparison),
            providerHeader = stringRes(R.string.swapAndPay_provider),
            amountHeader = stringRes(R.string.swapAndPay_youGet),
            rows = createComparisonRows(quotes, selectedProvider, onSelectProvider),
        )
    }

    private fun createComparisonRows(
        quotes: List<SwapQuote>,
        selectedProvider: SwapProvider,
        onSelectProvider: (SwapProvider) -> Unit
    ): List<SwapProviderQuoteState> =
        quotes.sortedWith(BEST_QUOTE_FIRST).map { quote ->
            SwapProviderQuoteState(
                provider = quote.provider,
                icon = quote.provider.icon(),
                name = quote.provider.displayName(),
                amount =
                    stringResByDynamicCurrencyNumber(
                        quote.amountOutFormatted.setScale(quote.destinationAsset.decimals, RoundingMode.DOWN),
                        quote.destinationAsset.tokenTicker
                    ),
                fiatAmount = stringResByDynamicCurrencyNumber(quote.amountOutUsd, FiatCurrency.USD.symbol),
                isSelected = quote.provider == selectedProvider,
                onClick = { onSelectProvider(quote.provider) }
            )
        }

    private fun SwapProvider.displayName(): StringResource =
        when (this) {
            SwapProvider.NEAR -> stringRes(R.string.swapAndPay_providerNear)
            SwapProvider.MAYA -> stringRes(R.string.swapAndPay_providerMaya)
            SwapProvider.FLASHNET -> stringRes(R.string.swapAndPay_providerFlashnet)
        }
}

/** The higher "You get" first; on a tie NEAR first, as the preselection prefers it. */
private val BEST_QUOTE_FIRST: Comparator<SwapQuote> =
    compareByDescending<SwapQuote> { it.amountOutFormatted }.thenBy { it.provider != SwapProvider.NEAR }
