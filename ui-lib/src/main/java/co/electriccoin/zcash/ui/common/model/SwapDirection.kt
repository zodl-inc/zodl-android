package co.electriccoin.zcash.ui.common.model

/** Direction of a swap relative to ZEC: selling ZEC for another asset, or buying ZEC. */
enum class SwapDirection { SWAP_FROM_ZEC, SWAP_INTO_ZEC }

/** The [SwapMode] a swap in this direction is quoted and priced in. */
fun SwapDirection.toSwapMode(): SwapMode =
    when (this) {
        SwapDirection.SWAP_FROM_ZEC -> SwapMode.EXACT_INPUT
        SwapDirection.SWAP_INTO_ZEC -> SwapMode.FLEX_INPUT
    }

/**
 * Whether [asset] can be quoted in this direction: every provider sells ZEC, but only NEAR swaps into ZEC, so an
 * asset only a sell-ZEC provider quotes is not offered for a swap into ZEC.
 */
fun SwapDirection.canSwap(asset: SwapAsset): Boolean =
    when (this) {
        SwapDirection.SWAP_FROM_ZEC -> true
        SwapDirection.SWAP_INTO_ZEC -> asset.isServedBy(SwapProvider.NEAR)
    }
