package co.electriccoin.zcash.ui.common.model

import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import java.math.BigDecimal

interface SwapAsset {
    val tokenTicker: String
    val tokenName: StringResource
    val tokenIcon: ImageResource
    val usdPrice: BigDecimal?
    val assetId: String
    val contractAddress: String?
    val decimals: Int
    val blockchain: SwapBlockchain

    val chainTicker: String
        get() = blockchain.chainTicker

    val chainName: StringResource
        get() = blockchain.chainName

    val chainIcon: ImageResource
        get() = blockchain.chainIcon
}

/**
 * A [SwapAsset] quoted by exactly one [SwapProvider]. Every provider-specific asset type implements it, so the
 * aggregation layer routes a sub-asset to its provider without knowing the concrete type.
 */
interface ProviderSwapAsset : SwapAsset {
    val provider: SwapProvider
}

fun SwapAsset.isSame(
    token: String,
    chain: String
): Boolean = tokenTicker.equals(token, true) && chainTicker.equals(chain, true)

/** The token and chain ticker of the ZEC asset, on both sides of the zec/zec pair. */
const val ZEC_TICKER = "zec"

val SwapAsset.isZCashAsset: Boolean
    get() = isSame(token = ZEC_TICKER, chain = ZEC_TICKER)
