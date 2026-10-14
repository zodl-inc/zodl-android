package co.electriccoin.zcash.ui.common.model

import java.math.BigDecimal
import java.time.Instant

interface SwapQuoteStatus {
    val originAsset: SwapAsset
    val destinationAsset: SwapAsset
    val depositAddress: SwapAddress

    /** The address the swapped asset is paid to; null while the provider has not reported it and none was saved. */
    val destinationAddress: SwapAddress?

    val timestamp: Instant
    val deadline: kotlin.time.Instant

    val status: SwapStatus

    val isSlippageRealized: Boolean
    val maxSlippage: BigDecimal
    val mode: SwapMode

    val amountInFee: BigDecimal

    /**
     * The amount sent, in units of the origin asset; null while the provider has not reported it and none was
     * saved.
     */
    val amountInFormatted: BigDecimal?
    val amountInUsd: BigDecimal?
    val amountOutFormatted: BigDecimal
    val amountOutUsd: BigDecimal
    val depositedAmountFormatted: BigDecimal?
    val refundedFormatted: BigDecimal?
}
