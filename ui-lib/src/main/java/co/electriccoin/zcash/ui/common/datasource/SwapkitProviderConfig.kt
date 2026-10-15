package co.electriccoin.zcash.ui.common.datasource

import co.electriccoin.zcash.ui.common.model.SwapProvider

/**
 * Everything that differs between the liquidity providers SwapKit routes, so one [SwapkitSwapDataSource] serves
 * all of them. Every such provider sells ZEC with an exact input, paid by a shielded send to the provider's
 * unified address carrying the swap memo.
 *
 * @param provider the app-side provider the data source's assets and quotes report.
 * @param tokensNamespace the `/tokens?provider=` namespace the asset list is read from.
 * @param quoteProviders the `/v3/quote` provider ids to request; a returned route carrying one of them is this
 * provider's.
 * @param excludedIdentifierPrefixes asset identifier prefixes the wallet does not offer for this provider.
 * @param excludedIdentifierPatterns asset identifiers matching any of these patterns are not offered for this
 * provider either; for exclusions a prefix cannot express.
 * @param memoAmountDecimals the decimal precision of the amounts inside the swap memo.
 * @param memoAssetShortCodes the short asset codes a swap memo may name its buy asset by, to the identifier each
 * stands for.
 * @param trackChainId the chain id `/track` takes alongside the deposit transaction hash.
 */
data class SwapkitProviderConfig(
    val provider: SwapProvider,
    val tokensNamespace: String,
    val quoteProviders: List<String>,
    val excludedIdentifierPrefixes: List<String>,
    val excludedIdentifierPatterns: List<Regex>,
    val memoAmountDecimals: Int,
    val memoAssetShortCodes: Map<String, String>,
    val trackChainId: String,
) {
    /** Whether the wallet offers the asset of this `/tokens` [identifier] for this provider. */
    fun offers(identifier: String): Boolean =
        excludedIdentifierPrefixes.none { identifier.startsWith(it) } &&
            excludedIdentifierPatterns.none { it.containsMatchIn(identifier) }

    companion object {
        /**
         * Maya Protocol. `/tokens` uses the `MAYACHAIN` namespace, but only the streaming variant is a routable
         * quote provider (`MAYACHAIN` alone answers `noRoutesFound`). Maya's own `MAYA.*` assets (CACAO) are
         * left out of the wallet's offer by product choice. Maya amounts are 1e8 base units whatever the asset's
         * decimals. The short codes are Maya's shortened native asset names; live memos name CACAO `c`, Maya's
         * documentation `m`, so both are kept.
         */
        val MAYA =
            SwapkitProviderConfig(
                provider = SwapProvider.MAYA,
                tokensNamespace = "MAYACHAIN",
                quoteProviders = listOf("MAYACHAIN_STREAMING"),
                excludedIdentifierPrefixes = listOf("MAYA."),
                excludedIdentifierPatterns = emptyList(),
                memoAmountDecimals = 8,
                memoAssetShortCodes =
                    mapOf(
                        "a" to "ARB.ETH",
                        "b" to "BTC.BTC",
                        "c" to "MAYA.CACAO",
                        "d" to "DASH.DASH",
                        "e" to "ETH.ETH",
                        "k" to "KUJI.KUJI",
                        "m" to "MAYA.CACAO",
                        "r" to "THOR.RUNE",
                        "x" to "XRD.XRD",
                        "z" to "ZEC.ZEC",
                    ),
                trackChainId = "zcash",
            )

        /**
         * Flashnet. `/tokens` and `/v3/quote` both use the `FLASHNET` id. Its shielded deposit flow is not confirmed
         * yet: a quote is offered only when `/v3/swap` answers with a shielded deposit unified address and a memo
         * that passes the same memo guard as Maya's (asset, destination, refund address, slippage floor), so a route
         * without them is never offered and its transparent `targetAddress` is never deposited to. The memo amount
         * precision follows Maya's 1e8 base units and no short asset codes are known, so a memo must name its asset
         * by its identifier or a bare `CHAIN.TICKER`.
         *
         * By product choice tokenized stocks are left out of the offer, which is easy to change here: every asset
         * of the Robinhood chain (`HOOD.*`, tokenized stocks, ETFs and memecoins) and the Solana xStocks, whose
         * identifiers name a ticker ending in `x`, dotted ones included, and a mint starting with `Xs`
         * (`SOL.AAPLx-Xs…`, `SOL.BRK.Bx-Xs…`). Stablecoins and native assets stay offered.
         */
        val FLASHNET =
            SwapkitProviderConfig(
                provider = SwapProvider.FLASHNET,
                tokensNamespace = "FLASHNET",
                quoteProviders = listOf("FLASHNET"),
                excludedIdentifierPrefixes = listOf("HOOD."),
                excludedIdentifierPatterns = listOf(Regex("^SOL\\.[^-]+x-Xs")),
                memoAmountDecimals = 8,
                memoAssetShortCodes = emptyMap(),
                trackChainId = "zcash",
            )

        /**
         * Every SwapKit-routed provider the app quotes, all with one `/v3/quote` per request. Adding one takes a
         * [SwapProvider] entry (with its icon and strings) and its config here.
         */
        val ALL = listOf(MAYA, FLASHNET)
    }
}
