package co.electriccoin.zcash.ui.common.datasource

import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchType
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * The fields of a SwapKit swap memo the wallet checks before signing:
 * `=:<asset>:<destination>/<refund>:<minOut>/<interval>/<quantity>:<affiliates>:<fees>`.
 *
 * @param minAmountOut the limit, in the provider's memo base units.
 */
internal data class SwapkitSwapMemo(
    val asset: String,
    val destination: String,
    val refund: String?,
    val minAmountOut: BigDecimal,
)

/** Parses a swap memo, or returns null when [memo] is not a swap instruction this guard understands. */
@Suppress("MagicNumber", "ReturnCount")
internal fun parseSwapkitSwapMemo(memo: String): SwapkitSwapMemo? {
    val parts = memo.split(':')
    if (parts.size < 4 || parts[0].uppercase() !in SWAP_MEMO_FUNCTIONS) return null
    val asset = parts[1].takeIf { it.isNotBlank() } ?: return null
    val addresses = parts[2].split('/')
    val destination = addresses[0].takeIf { it.isNotBlank() } ?: return null
    val refund = addresses.getOrNull(1)?.takeIf { it.isNotBlank() }
    val minAmountOut =
        parts[3]
            .split('/')[0]
            .toBigDecimalOrNull()
            ?.takeIf { it.signum() >= 0 }
            ?: return null
    return SwapkitSwapMemo(asset = asset, destination = destination, refund = refund, minAmountOut = minAmountOut)
}

/**
 * Rejects a quote whose memo would not do what the user asked for. The memo alone instructs the provider, so it
 * must buy [buyAssetId], pay [destinationAddress], refund to [refundAddress] and set a limit no lower than
 * [minAmountOutFormatted], the slippage floor of the quote. The limit is compared in the memo's base units of
 * [SwapkitProviderConfig.memoAmountDecimals], allowing one unit for the provider's rounding; while that precision
 * is unconfirmed (null) the limit cannot be checked, so the guard fails closed and the quote is unusable. The asset
 * and the addresses are checked first, so a memo paying elsewhere is still reported as a mismatch.
 * [catalogAssetIds] are the identifiers of every asset the provider lists, which decide whether a memo naming a
 * token without its contract still names exactly one asset.
 *
 * @throws SwapQuoteUnusableException when the memo cannot be parsed, the provider's memo amount precision is
 * unconfirmed, or [minAmountOutFormatted] is not positive.
 * @throws SwapQuoteMismatchException.Rejected when a field disagrees with the request.
 */
@Suppress("ThrowsCount")
internal fun requireSwapkitMemoMatchesRequest(
    memo: String,
    config: SwapkitProviderConfig,
    buyAssetId: String,
    destinationAddress: String,
    refundAddress: String,
    minAmountOutFormatted: BigDecimal,
    catalogAssetIds: Collection<String>,
) {
    val parsed = parseSwapkitSwapMemo(memo) ?: throw SwapQuoteUnusableException("the deposit memo is not a swap")
    if (!memoAssetMatches(parsed.asset, buyAssetId, config, catalogAssetIds)) {
        throw SwapQuoteMismatchException.Rejected(
            type = SwapQuoteMismatchType.DESTINATION_ASSET,
            message = "Swap memo asset mismatch: expected $buyAssetId but the memo buys ${parsed.asset}"
        )
    }
    if (parsed.destination != destinationAddress) {
        throw SwapQuoteMismatchException.Rejected(
            type = SwapQuoteMismatchType.RECIPIENT_ADDRESS,
            message = "Swap memo address mismatch: expected destinationAddress=$destinationAddress"
        )
    }
    if (parsed.refund != refundAddress) {
        throw SwapQuoteMismatchException.Rejected(
            type = SwapQuoteMismatchType.REFUND_ADDRESS,
            message = "Swap memo address mismatch: expected refundAddress=$refundAddress"
        )
    }
    val memoAmountDecimals =
        config.memoAmountDecimals
            ?: throw SwapQuoteUnusableException("the memo amount units of ${config.provider} are unconfirmed")
    if (minAmountOutFormatted.signum() <= 0) throw SwapQuoteUnusableException("the slippage floor is not positive")
    val floor =
        minAmountOutFormatted
            .movePointRight(memoAmountDecimals)
            .setScale(0, RoundingMode.DOWN)
            .subtract(BigDecimal.ONE)
    if (parsed.minAmountOut < floor) {
        throw SwapQuoteMismatchException.Rejected(
            type = SwapQuoteMismatchType.SLIPPAGE_EXCEEDED,
            message = "Swap memo limit is below the quoted slippage floor"
        )
    }
}

/**
 * The memo names the buy asset by its full identifier, by a short code of [SwapkitProviderConfig.memoAssetShortCodes],
 * by its identifier with the token contract shortened to a suffix (`ETH.USDC-EB48`), or by its bare `CHAIN.TICKER`
 * (`ETH.USDC`). The provider resolves a bare or shortened token to its deepest pool, so a bare `CHAIN.TICKER` is
 * accepted only while [catalogAssetIds] hold exactly one asset of that chain and ticker.
 */
private fun memoAssetMatches(
    memoAsset: String,
    buyAssetId: String,
    config: SwapkitProviderConfig,
    catalogAssetIds: Collection<String>,
): Boolean {
    val shortCode = config.memoAssetShortCodes[memoAsset.lowercase()]
    return when {
        memoAsset.equals(buyAssetId, ignoreCase = true) -> true
        shortCode != null -> shortCode.equals(buyAssetId, ignoreCase = true)
        '-' in memoAsset -> memoContractSuffixMatches(memoAsset, buyAssetId)
        else -> memoChainTickerMatches(memoAsset, buyAssetId, catalogAssetIds)
    }
}

/**
 * Whether [memo] names its buy asset by a bare `CHAIN.TICKER`, the one form [requireSwapkitMemoMatchesRequest]
 * checks against the asset catalog: not the full [buyAssetId], not a short code of
 * [SwapkitProviderConfig.memoAssetShortCodes] and not an identifier with a contract suffix. A memo that cannot be
 * parsed needs no catalog, because the guard rejects it first.
 */
internal fun swapkitMemoNamesBareChainTicker(
    memo: String,
    buyAssetId: String,
    config: SwapkitProviderConfig,
): Boolean {
    val memoAsset = parseSwapkitSwapMemo(memo)?.asset ?: return false
    return !memoAsset.equals(buyAssetId, ignoreCase = true) &&
        config.memoAssetShortCodes[memoAsset.lowercase()] == null &&
        '-' !in memoAsset
}

private fun memoContractSuffixMatches(memoAsset: String, buyAssetId: String): Boolean {
    val memoContract = memoAsset.substringAfter('-', missingDelimiterValue = "")
    val buyContract = buyAssetId.substringAfter('-', missingDelimiterValue = "")
    return memoContract.isNotEmpty() &&
        memoAsset.substringBefore('-').equals(buyAssetId.substringBefore('-'), ignoreCase = true) &&
        buyContract.endsWith(memoContract, ignoreCase = true)
}

private fun memoChainTickerMatches(
    memoAsset: String,
    buyAssetId: String,
    catalogAssetIds: Collection<String>,
): Boolean =
    memoAsset.equals(buyAssetId.substringBefore('-'), ignoreCase = true) &&
        catalogAssetIds
            .map { it.substringBefore('-') }
            .count { it.equals(memoAsset, ignoreCase = true) } == 1

private val SWAP_MEMO_FUNCTIONS = setOf("=", "SWAP", "S")
