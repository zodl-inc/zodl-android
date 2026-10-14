package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.zcash.crash.android.GlobalCrashReporter
import co.electriccoin.zcash.preference.StandardPreferenceProvider
import co.electriccoin.zcash.preference.model.entry.PreferenceKey
import co.electriccoin.zcash.preference.model.entry.StringPreferenceDefault
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.near.NearSwapAsset
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

interface SwapAssetCacheProvider {
    suspend fun get(): List<SwapAsset>

    suspend fun store(assets: List<SwapAsset>)
}

/**
 * Caches the asset metadata of one [swapProvider]. Each provider gets its own preference key, so the
 * provider repositories never overwrite each other's catalog; NEAR keeps the original key so
 * existing installs keep their cache.
 */
class SwapAssetCacheProviderImpl(
    private val swapProvider: SwapProvider,
    private val standardPreferenceProvider: StandardPreferenceProvider,
    private val tokenIconProvider: TokenIconProvider,
    private val tokenNameProvider: TokenNameProvider,
    private val blockchainProvider: BlockchainProvider,
) : SwapAssetCacheProvider {
    private val preference = StringPreferenceDefault(PreferenceKey(cacheKey(swapProvider)), "")
    private val json = Json { ignoreUnknownKeys = true }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun get(): List<SwapAsset> =
        try {
            preference
                .getValue(standardPreferenceProvider())
                .takeIf { it.isNotEmpty() }
                ?.let { json.decodeFromString<List<CachedSwapAsset>>(it) }
                .orEmpty()
                .map { it.toSwapAsset() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            GlobalCrashReporter.reportCaughtException(e)
            emptyList()
        }

    override suspend fun store(assets: List<SwapAsset>) {
        val cachedAssets =
            assets.map {
                CachedSwapAsset(
                    assetId = it.assetId,
                    tokenTicker = it.tokenTicker,
                    chainTicker = it.chainTicker,
                    decimals = it.decimals,
                )
            }
        val encoded = json.encodeToString(cachedAssets)
        val preferences = standardPreferenceProvider()
        if (preference.getValue(preferences) != encoded) {
            preference.putValue(preferences, encoded)
        }
    }

    private fun CachedSwapAsset.toSwapAsset(): SwapAsset =
        when (swapProvider) {
            SwapProvider.NEAR -> {
                NearSwapAsset(
                    tokenTicker = tokenTicker,
                    tokenName = tokenNameProvider.getName(tokenTicker),
                    tokenIcon = tokenIconProvider.getIcon(tokenTicker),
                    usdPrice = null,
                    assetId = assetId,
                    decimals = decimals,
                    blockchain = blockchainProvider.getBlockchain(chainTicker),
                )
            }

            else -> {
                SwapkitSwapAsset(
                    provider = swapProvider,
                    tokenTicker = tokenTicker,
                    tokenName = tokenNameProvider.getName(tokenTicker),
                    tokenIcon = tokenIconProvider.getIcon(tokenTicker),
                    blockchain = blockchainProvider.getBlockchain(chainTicker),
                    usdPrice = null,
                    assetId = assetId,
                    decimals = decimals,
                )
            }
        }

    @Serializable
    private data class CachedSwapAsset(
        val assetId: String,
        val tokenTicker: String,
        val chainTicker: String,
        val decimals: Int,
    )

    internal companion object {
        private const val NEAR_CACHE_KEY = "swap_asset_metadata_cache_v1"

        /**
         * NEAR keeps the original key; every other provider is keyed by its persisted [SwapProvider.value]
         * (`swap_asset_metadata_cache_maya_v1` for Maya).
         */
        fun cacheKey(swapProvider: SwapProvider): String =
            when (swapProvider) {
                SwapProvider.NEAR -> NEAR_CACHE_KEY
                else -> "swap_asset_metadata_cache_${swapProvider.value}_v1"
            }
    }
}
