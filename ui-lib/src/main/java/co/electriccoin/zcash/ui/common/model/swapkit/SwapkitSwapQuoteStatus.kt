package co.electriccoin.zcash.ui.common.model.swapkit

import co.electriccoin.zcash.ui.common.model.SwapAddress
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapStatus
import java.math.BigDecimal
import java.time.Instant

/**
 * A [SwapQuoteStatus] built in `SwapkitSwapDataSource.checkSwapStatus` from `/track`, the loaded assets and the
 * persisted swap metadata. Until `/track` describes the swap rather than the deposit alone, every field comes from
 * the metadata saved when the deposit was sent, and a value saved without stays null. `/track` echoes neither the
 * quote nor any USD or slippage figure, so [maxSlippage], [amountInFee], [timestamp] and [deadline] always come
 * from the metadata, and [amountInUsd] and [amountOutUsd] from the quote-time USD values saved with it, else the
 * loaded asset prices. [isSlippageRealized] is always false: SwapKit never reports a realized slippage.
 */
data class SwapkitSwapQuoteStatus(
    override val originAsset: SwapAsset,
    override val destinationAsset: SwapAsset,
    override val depositAddress: SwapAddress,
    override val destinationAddress: SwapAddress?,
    override val status: SwapStatus,
    override val amountInFormatted: BigDecimal?,
    override val amountInUsd: BigDecimal?,
    override val amountOutFormatted: BigDecimal,
    override val amountOutUsd: BigDecimal,
    override val amountInFee: BigDecimal,
    override val maxSlippage: BigDecimal,
    override val depositedAmountFormatted: BigDecimal?,
    override val refundedFormatted: BigDecimal?,
    override val timestamp: Instant,
    override val deadline: kotlin.time.Instant,
) : SwapQuoteStatus {
    override val isSlippageRealized: Boolean = false
    override val mode: SwapMode = SwapMode.EXACT_INPUT
}
