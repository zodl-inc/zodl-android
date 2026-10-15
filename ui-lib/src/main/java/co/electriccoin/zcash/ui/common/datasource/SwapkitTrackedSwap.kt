package co.electriccoin.zcash.ui.common.datasource

import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackResponseDto
import java.math.BigDecimal

/**
 * What a `/track` response reports about the swap itself, read by [describedSwap]. Every amount is positive or
 * null, every address non-blank or null.
 *
 * @param fromAsset the SwapKit identifier of the asset sold, or null when the response names none.
 * @param status the swap's state, `status` falling back to `trackingStatus`.
 * @param depositedAmount the amount the provider received.
 * @param receivedAmount the amount the swap paid out: the destination asset, or the refund on a refunded swap.
 * @param toAddress the address the swap paid out to.
 */
internal data class SwapkitTrackedSwap(
    val fromAsset: String?,
    val status: String?,
    val depositedAmount: BigDecimal?,
    val receivedAmount: BigDecimal?,
    val toAddress: String?,
)

/**
 * The swap to [destinationAssetId] this response describes, or null when it describes only the deposit.
 *
 * Until the provider has observed the deposit, SwapKit answers with the deposit transaction alone: type
 * `native_send`, the sell asset on both sides, `-1` amounts and the status of that transaction, which says nothing
 * about the swap. A response describes the swap when its last leg paying [destinationAssetId] is found, or when its
 * top level is a swap (type `swap`, or no type) paying [destinationAssetId]; a top-level `swap` that was refunded
 * describes it too, whatever asset the refund is paid in. Any other shape (a `native_send`, an unknown type, a
 * response paying the sell asset or none) describes only the deposit.
 *
 * The top level gives the status when it describes the swap, else the leg does; the leg gives the amount and
 * address paid out when it has them.
 */
internal fun SwapkitTrackResponseDto.describedSwap(destinationAssetId: String): SwapkitTrackedSwap? {
    val firstLeg = legs?.firstOrNull()
    val leg = legs?.lastOrNull { it.toAsset.names(destinationAssetId) }
    val isTopLevelSwap = isTopLevelSwapTo(destinationAssetId)
    if (leg == null && !isTopLevelSwap) return null
    val topLevelStatus = (status.nonBlank() ?: trackingStatus.nonBlank()).takeIf { isTopLevelSwap }
    return SwapkitTrackedSwap(
        fromAsset = fromAsset.nonBlank() ?: firstLeg?.fromAsset.nonBlank(),
        status = topLevelStatus ?: leg?.status.nonBlank() ?: leg?.trackingStatus.nonBlank(),
        depositedAmount = fromAmount.positive() ?: firstLeg?.fromAmount.positive(),
        receivedAmount = leg?.toAmount.positive() ?: toAmount.positive().takeIf { isTopLevelSwap },
        toAddress = leg?.toAddress.nonBlank() ?: toAddress.nonBlank().takeIf { isTopLevelSwap },
    )
}

private fun SwapkitTrackResponseDto.isTopLevelSwapTo(destinationAssetId: String): Boolean {
    val kind = type.nonBlank()?.lowercase()
    return when {
        kind != null && kind != TRACK_TYPE_SWAP -> false
        toAsset.names(destinationAssetId) -> true
        else -> kind == TRACK_TYPE_SWAP && status.equals(TRACK_STATUS_REFUNDED, ignoreCase = true)
    }
}

private fun String?.names(assetId: String): Boolean = this?.trim().equals(assetId, ignoreCase = true)

private fun String?.nonBlank(): String? = this?.takeIf { it.isNotBlank() }

private fun BigDecimal?.positive(): BigDecimal? = this?.takeIf { it.signum() > 0 }

private const val TRACK_TYPE_SWAP = "swap"

private const val TRACK_STATUS_REFUNDED = "refunded"
