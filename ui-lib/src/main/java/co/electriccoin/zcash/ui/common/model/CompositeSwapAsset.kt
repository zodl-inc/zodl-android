package co.electriccoin.zcash.ui.common.model

import co.electriccoin.zcash.ui.common.model.near.NearSwapAsset
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import java.math.BigDecimal

/**
 * One token offered by several providers. Its properties come from the first sub-asset with a positive price, NEAR's
 * first, so cached unpriced metadata never hides a live price; they are initialised once, not computed by getters.
 * [assetId] changes whenever a provider joins or leaves, so a selection is matched by [findSameAsset] instead.
 */
data class CompositeSwapAsset(
    val assets: List<SwapAsset>
) : SwapAsset {
    init {
        require(assets.isNotEmpty()) { "CompositeSwapAsset requires at least one asset" }
    }

    private val primary: SwapAsset =
        assets.sortedBy { it.swapProvider != SwapProvider.NEAR }.let { ordered ->
            ordered.firstOrNull { it.hasUsdPrice } ?: ordered.first()
        }

    override val tokenTicker: String = primary.tokenTicker
    override val tokenName: StringResource = primary.tokenName
    override val tokenIcon: ImageResource = primary.tokenIcon
    override val usdPrice: BigDecimal? = primary.usdPrice
    override val assetId: String = assets.joinToString(separator = "|") { it.assetId }
    override val contractAddress: String? = assets.firstNotNullOfOrNull { it.contractAddress }
    override val decimals: Int = primary.decimals
    override val blockchain: SwapBlockchain = primary.blockchain
}

/** The provider that quotes this asset, or null for an asset that is not provider-specific (a composite). */
val SwapAsset.swapProvider: SwapProvider?
    get() = (this as? ProviderSwapAsset)?.provider

/** The sub-asset to send to [provider]: the composite's own sub-asset, or this asset when [provider] quotes it. */
fun SwapAsset.subAssetFor(provider: SwapProvider): SwapAsset? =
    when (this) {
        is CompositeSwapAsset -> assets.firstOrNull { it.swapProvider == provider }
        else -> takeIf { it.swapProvider == provider }
    }

/** The one asset of this list, a [CompositeSwapAsset] of several, or null when it is empty. */
internal fun List<SwapAsset>.singleOrComposite(): SwapAsset? =
    when (size) {
        0 -> null
        1 -> single()
        else -> CompositeSwapAsset(this)
    }

/** Whether [provider] can quote this asset, directly or through a composite's sub-asset. */
fun SwapAsset.isServedBy(provider: SwapProvider): Boolean = subAssetFor(provider) != null

/** Whether this asset carries a positive USD price, which a quote and its amounts need. */
val SwapAsset.hasUsdPrice: Boolean
    get() = usdPrice?.let { it > BigDecimal.ZERO } == true

/**
 * The (chain, token) pair the aggregator groups provider assets by before merging them; see
 * [swapIdentifier] and [swapContract] for what may merge within one group. Two assets of one provider never merge,
 * even when they share it.
 */
val SwapAsset.swapMergeKey: String
    get() = "${chainTicker.lowercase()}:${tokenTicker.lowercase()}"

/**
 * The provider-independent identifier of a SwapKit asset (`CHAIN.TICKER[-CONTRACT]`, uppercase), which every
 * SwapKit-routed provider names the same token by; null for any other asset. SwapKit assets of a (chain, token)
 * pair merge only when their identifiers are equal, so two contracts sharing a ticker never merge.
 */
val SwapAsset.swapIdentifier: String?
    get() = (this as? SwapkitSwapAsset)?.assetId?.uppercase()

/**
 * The token contract this asset exposes, or null for a native asset or one that does not reveal it: the part of a
 * SwapKit identifier after `CHAIN.TICKER-`, or for a NEAR asset the EVM address an Omni-bridged id encodes
 * (`nep141:<chain>-0x<address>.omft.near`), else the contract address NEAR's `/tokens` lists for it. A NEAR asset
 * with neither is matched to a SwapKit asset by (chain, token) alone, and only when that match is unambiguous. A
 * composite exposes its sub-assets' one. Compared ignoring case.
 */
val SwapAsset.swapContract: String?
    get() =
        when (this) {
            is CompositeSwapAsset -> {
                assets.firstNotNullOfOrNull { it.swapContract }
            }

            is SwapkitSwapAsset -> {
                assetId.substringAfter('.', "").substringAfter('-', "").ifEmpty { null }
            }

            is NearSwapAsset -> {
                NEAR_OMFT_EVM_ASSET_ID.matchEntire(assetId)?.groupValues?.get(1)
                    ?: contractAddress?.takeIf { it.isNotBlank() }
            }

            else -> {
                null
            }
        }

private val NEAR_OMFT_EVM_ASSET_ID = Regex("nep141:[a-z0-9]+-(0x[0-9a-f]{40})\\.omft\\.near", RegexOption.IGNORE_CASE)

/** The ids of the provider assets this asset stands for: a composite's sub-assets, or the asset itself. */
val SwapAsset.providerAssetIds: Set<String>
    get() =
        when (this) {
            is CompositeSwapAsset -> assets.mapTo(mutableSetOf()) { it.assetId }
            else -> setOf(assetId)
        }

/**
 * The entry of this catalog that stands for the same asset as [asset]: the one with its id, else the one sharing a
 * provider asset with it, so a selection survives a composite gaining or losing a provider across refreshes.
 */
fun List<SwapAsset>.findSameAsset(asset: SwapAsset): SwapAsset? {
    val ids = asset.providerAssetIds
    return firstOrNull { it.assetId == asset.assetId }
        ?: firstOrNull { candidate -> candidate.providerAssetIds.any { it in ids } }
}

/**
 * The [swapMergeKey]s several entries of this catalog share: rows a picker would otherwise show identically (the
 * same token on the same chain, kept apart because the assets differ), so it can tell them apart by their
 * [swapContract].
 */
fun List<SwapAsset>.sharedMergeKeys(): Set<String> =
    groupingBy { it.swapMergeKey }
        .eachCount()
        .filterValues { it > 1 }
        .keys
