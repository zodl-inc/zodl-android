package co.electriccoin.zcash.ui.common.model.swapkit

import cash.z.ecc.android.sdk.ext.convertZatoshiToZec
import cash.z.ecc.android.sdk.ext.convertZecToZatoshi
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.sdk.extension.ZERO
import co.electriccoin.zcash.ui.common.model.SwapAddress
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import java.math.BigDecimal
import java.math.MathContext
import kotlin.time.Instant

/**
 * A [SwapQuote] of a SwapKit-routed provider: an exact-input sale of ZEC paid by [amountIn] to the transparent
 * [depositAddress] plus a zero-valued note carrying [depositMemo] to [depositMemoAddress]. The provider takes its fees
 * from the swap, so none is added to what the wallet sends; without a ZEC price the USD values are null.
 *
 * @param originUsdPrice the quote-time USD price of ZEC, or null when unknown.
 * @param providerFeesUsd the USD value of every itemised fee of the quote.
 * @param affiliateFeeUsd the USD value of the affiliate fees among them.
 * @param depositMemo the swap instruction memo the deposit's memo note carries.
 * @param depositMemoAddress the provider's unified address the zero-valued memo note is paid to.
 * @param swapId the provider's id of the swap, kept for tracking and support.
 * @param trackingChainId the chain id the provider tracks the deposit transaction on.
 * @param minAmountOutFormatted the least the destination receives within the slippage tolerance.
 */
@Suppress("LongParameterList")
class SwapkitSwapQuote(
    originUsdPrice: BigDecimal?,
    destinationUsdPrice: BigDecimal,
    val providerFeesUsd: BigDecimal,
    override val affiliateFeeUsd: BigDecimal,
    override val provider: SwapProvider,
    override val originAsset: SwapAsset,
    override val destinationAsset: SwapAsset,
    override val depositAddress: SwapAddress,
    override val destinationAddress: SwapAddress,
    override val refundAddress: SwapAddress,
    override val amountInFormatted: BigDecimal,
    override val amountOutFormatted: BigDecimal,
    override val slippage: BigDecimal,
    override val timestamp: Instant,
    override val deadline: Instant,
    override val depositMemo: String,
    override val depositMemoAddress: SwapAddress,
    override val swapId: String?,
    override val trackingChainId: String?,
    val minAmountOutFormatted: BigDecimal,
) : SwapQuote {
    init {
        require(amountInFormatted.signum() > 0) {
            "Swap quote has non-positive amountInFormatted=$amountInFormatted"
        }
    }

    override val mode = SwapMode.EXACT_INPUT

    override val amountIn: BigDecimal = amountInFormatted.movePointRight(ZEC_DECIMALS)
    override val amountInUsd: BigDecimal? =
        originUsdPrice?.takeIf { it.signum() > 0 }?.let { amountInFormatted.multiply(it, MathContext.DECIMAL128) }

    override val amountOut: BigDecimal = amountOutFormatted.movePointRight(destinationAsset.decimals)
    override val amountOutUsd: BigDecimal = amountOutFormatted.multiply(destinationUsdPrice, MathContext.DECIMAL128)

    override val zecExchangeRate: BigDecimal? = amountInUsd?.divide(amountInFormatted, MathContext.DECIMAL128)

    override val affiliateFee: BigDecimal = affiliateFeeUsd.toZec()

    override val affiliateFeeZatoshi: Zatoshi = affiliateFee.coerceAtLeast(BigDecimal.ZERO).convertZecToZatoshi()

    private val providerFeesZatoshi: Zatoshi =
        providerFeesUsd.toZec().coerceAtLeast(BigDecimal.ZERO).convertZecToZatoshi()

    override fun getTotal(proposal: Proposal?) = amountInFormatted + (getZecFee(proposal) ?: BigDecimal.ZERO)

    override fun getTotalUsd(proposal: Proposal?): BigDecimal? = amountInUsd?.let { it + getZecFeeUsd(proposal) }

    override fun getTotalFeesUsd(proposal: Proposal?) = providerFeesUsd + getZecFeeUsd(proposal)

    override fun getTotalFeesZatoshi(proposal: Proposal?): Zatoshi =
        (proposal?.totalFeeRequired() ?: Zatoshi.ZERO) + providerFeesZatoshi

    private fun BigDecimal.toZec(): BigDecimal =
        zecExchangeRate?.let { divide(it, MathContext.DECIMAL128) } ?: BigDecimal.ZERO

    private fun getZecFee(proposal: Proposal?): BigDecimal? = proposal?.totalFeeRequired()?.convertZatoshiToZec()

    private fun getZecFeeUsd(proposal: Proposal?): BigDecimal =
        zecExchangeRate?.multiply(getZecFee(proposal) ?: BigDecimal.ZERO, MathContext.DECIMAL128) ?: BigDecimal.ZERO
}

/** The decimals of ZEC: one ZEC is 10^8 zatoshi. */
internal const val ZEC_DECIMALS = 8
