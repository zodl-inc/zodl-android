package co.electriccoin.zcash.ui.common.model

import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.Zatoshi
import java.math.BigDecimal
import kotlin.time.Instant

interface SwapQuote {
    val originAsset: SwapAsset
    val destinationAsset: SwapAsset
    val depositAddress: SwapAddress
    val destinationAddress: SwapAddress
    val refundAddress: SwapAddress
    val provider: SwapProvider
    val mode: SwapMode

    /** The USD price of one ZEC at quote time, or null when the provider's quote has no ZEC price. */
    val zecExchangeRate: BigDecimal?

    val amountIn: BigDecimal
    val amountInFormatted: BigDecimal

    /** The USD value of [amountInFormatted], or null when no ZEC price is known; never shown as zero. */
    val amountInUsd: BigDecimal?

    val amountOut: BigDecimal
    val amountOutUsd: BigDecimal
    val amountOutFormatted: BigDecimal

    val affiliateFee: BigDecimal
    val affiliateFeeZatoshi: Zatoshi
    val affiliateFeeUsd: BigDecimal

    val timestamp: Instant
    val deadline: Instant

    val slippage: BigDecimal

    /**
     * The memo the ZEC deposit must carry, or null when the deposit is a plain send. A provider that requires it
     * identifies the swap by this memo alone. It rides on the deposit to [depositAddress], or, when
     * [depositMemoAddress] is set, on a separate zero-valued note to that address.
     */
    val depositMemo: String?
        get() = null

    /**
     * The address of the zero-valued shielded note that carries [depositMemo], or null when the memo, if any, rides
     * on the deposit to [depositAddress] itself. When set, the deposit is one transaction with two outputs: the
     * exact input to [depositAddress] without a memo, and the memo note to this address, which never carries value.
     */
    val depositMemoAddress: SwapAddress?
        get() = null

    /** The provider's id of this swap, when it has one besides the deposit address. */
    val swapId: String?
        get() = null

    /** The chain id the provider tracks the deposit transaction on, when it tracks swaps by transaction. */
    val trackingChainId: String?
        get() = null

    fun getTotal(proposal: Proposal?): BigDecimal

    /** The USD value of [getTotal], or null when no ZEC price is known. */
    fun getTotalUsd(proposal: Proposal?): BigDecimal?

    fun getTotalFeesUsd(proposal: Proposal?): BigDecimal

    fun getTotalFeesZatoshi(proposal: Proposal?): Zatoshi
}

/**
 * The order of the best quote first: the higher "You get" (received) amount, and on a tie NEAR's quote. The quote
 * preselection picks the first quote in this order and the quote sheet's comparison lists the quotes in it, so the
 * preselected quote is always the top row.
 */
internal val BEST_SWAP_QUOTE_FIRST: Comparator<SwapQuote> =
    compareByDescending<SwapQuote> { it.amountOutFormatted }.thenBy { it.provider != SwapProvider.NEAR }
