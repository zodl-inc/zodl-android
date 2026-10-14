package co.electriccoin.zcash.ui.common.model.swapkit

import co.electriccoin.zcash.ui.common.model.ProviderSwapAsset
import co.electriccoin.zcash.ui.common.model.SwapBlockchain
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import java.math.BigDecimal

/**
 * A [ProviderSwapAsset] sourced from SwapKit for one SwapKit-routed [provider]. Built in
 * `SwapkitSwapDataSource.getSupportedTokens` from `/tokens?provider=<namespace>` enriched with `POST /price`:
 * the token list carries no price, so [usdPrice] is supplied separately. [assetId] is the SwapKit
 * `CHAIN.TICKER[-ADDRESS]` identifier used verbatim as `sellAsset`/`buyAsset` on `/v3/quote`.
 */
data class SwapkitSwapAsset(
    override val provider: SwapProvider,
    override val tokenTicker: String,
    override val tokenName: StringResource,
    override val tokenIcon: ImageResource,
    override val blockchain: SwapBlockchain,
    override val usdPrice: BigDecimal?,
    override val assetId: String,
    override val decimals: Int,
) : ProviderSwapAsset
