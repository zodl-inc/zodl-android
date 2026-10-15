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
    val memoAmountDecimals: Int,
    val memoAssetShortCodes: Map<String, String>,
    val trackChainId: String,
) {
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
         * Every SwapKit-routed provider the app quotes, all with one `/v3/quote` per request. Adding one takes a
         * [SwapProvider] entry (with its icon and strings) and its config here.
         */
        val ALL = listOf(MAYA)
    }
}
