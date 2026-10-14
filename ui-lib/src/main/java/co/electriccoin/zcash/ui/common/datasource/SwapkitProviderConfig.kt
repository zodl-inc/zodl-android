package co.electriccoin.zcash.ui.common.datasource

import co.electriccoin.zcash.ui.common.model.SwapProvider

/**
 * Everything that differs between the liquidity providers SwapKit routes, so one [SwapkitSwapDataSource] serves
 * each of them.
 *
 * @param provider the app-side provider the data source's assets and quotes report.
 * @param tokensNamespace the `/tokens?provider=` namespace the asset list is read from.
 * @param quoteProviders the `/v3/quote` provider ids to request; the returned route must carry one of them.
 * @param excludedIdentifierPrefixes asset identifier prefixes the provider lists but cannot route.
 * @param isSellZecOnly whether the provider only sells ZEC, so it never serves a swap into ZEC.
 * @param supportsExactOutput whether the provider quotes exact-output swaps.
 * @param requiresShieldedMemoDeposit whether the deposit is a shielded send to the provider's unified address
 * carrying the swap memo, rather than a plain send to a deposit address.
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
    val isSellZecOnly: Boolean,
    val supportsExactOutput: Boolean,
    val requiresShieldedMemoDeposit: Boolean,
    val memoAmountDecimals: Int,
    val memoAssetShortCodes: Map<String, String>,
    val trackChainId: String,
) {
    companion object {
        /**
         * Maya Protocol. `/tokens` uses the `MAYACHAIN` namespace, but only the streaming variant is a routable
         * quote provider (`MAYACHAIN` alone answers `noRoutesFound`). Maya's own `MAYA.*` assets are not
         * swappable from the wallet. Maya amounts are 1e8 base units whatever the asset's decimals.
         */
        val MAYA =
            SwapkitProviderConfig(
                provider = SwapProvider.MAYA,
                tokensNamespace = "MAYACHAIN",
                quoteProviders = listOf("MAYACHAIN_STREAMING"),
                excludedIdentifierPrefixes = listOf("MAYA."),
                isSellZecOnly = true,
                supportsExactOutput = false,
                requiresShieldedMemoDeposit = true,
                memoAmountDecimals = 8,
                memoAssetShortCodes = mapOf("b" to "BTC.BTC", "e" to "ETH.ETH"),
                trackChainId = "zcash",
            )

        /** Every SwapKit-routed provider the app quotes. */
        val ALL = listOf(MAYA)
    }
}
