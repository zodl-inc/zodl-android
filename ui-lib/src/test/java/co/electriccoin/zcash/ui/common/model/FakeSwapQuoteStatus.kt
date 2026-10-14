package co.electriccoin.zcash.ui.common.model

import java.math.BigDecimal
import java.time.Instant

/**
 * Hand-written [SwapQuoteStatus] double for tests. Cannot be a mockk: stubbing a member that returns a
 * `@JvmInline value class` (every [SwapAddress] impl is one) hangs mockk, so the address fields are constructed
 * directly here.
 */
data class FakeSwapQuoteStatus(
    override val status: SwapStatus,
    override val depositAddress: SwapAddress = DynamicSwapAddress("deposit-address"),
    override val originAsset: SwapAsset = SwapAssetTestFixture.zecAsset(),
    override val destinationAsset: SwapAsset = SwapAssetTestFixture.asset(),
    override val destinationAddress: SwapAddress? = DynamicSwapAddress("destination-address"),
    override val timestamp: Instant = Instant.ofEpochSecond(1_700_000_000),
    override val deadline: kotlin.time.Instant = kotlin.time.Instant.fromEpochSeconds(1_700_000_600),
    override val isSlippageRealized: Boolean = false,
    override val maxSlippage: BigDecimal = BigDecimal.ONE,
    override val mode: SwapMode = SwapMode.EXACT_INPUT,
    override val amountInFee: BigDecimal = BigDecimal.ZERO,
    override val amountInFormatted: BigDecimal? = BigDecimal.ONE,
    override val amountInUsd: BigDecimal? = BigDecimal.ONE,
    override val amountOutFormatted: BigDecimal = BigDecimal.ONE,
    override val amountOutUsd: BigDecimal = BigDecimal.ONE,
    override val depositedAmountFormatted: BigDecimal? = null,
    override val refundedFormatted: BigDecimal? = null,
) : SwapQuoteStatus
