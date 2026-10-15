package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.zcash.preference.StandardPreferenceProvider
import co.electriccoin.zcash.preference.api.PreferenceProvider
import co.electriccoin.zcash.preference.model.entry.PreferenceKey
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.near.NearSwapAsset
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SwapAssetCacheProviderTest {
    @Test
    fun storedMetadataRoundTripsWithoutPricesAndDuplicateWrites() =
        runTest {
            val preferences = RecordingPreferenceProvider()
            val provider = provider(preferences)
            val asset = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")

            provider.store(listOf(asset))
            provider.store(listOf(asset))
            val restored = provider.get().single()

            assertEquals(1, preferences.writeCount)
            assertEquals(asset.assetId, restored.assetId)
            assertEquals(asset.tokenTicker, restored.tokenTicker)
            assertEquals(asset.chainTicker, restored.chainTicker)
            assertEquals(asset.decimals, restored.decimals)
            assertNull(restored.usdPrice)
        }

    @Test
    fun unknownFieldsFromOlderSchemasAreIgnored() =
        runTest {
            val preferences =
                RecordingPreferenceProvider(
                    """
                    [
                        {"assetId":"btc-btc","tokenTicker":"btc","chainTicker":"btc","contractAddress":"old","decimals":8}
                    ]
                    """.trimIndent()
                )

            val restored = provider(preferences).get().single()

            assertEquals("btc-btc", restored.assetId)
            assertEquals("btc", restored.tokenTicker)
            assertEquals(8, restored.decimals)
        }

    @Test
    fun nearKeepsTheOriginalCacheKey() =
        runTest {
            val preferences =
                RecordingPreferenceProvider(
                    """[{"assetId":"btc-btc","tokenTicker":"btc","chainTicker":"btc","decimals":8}]"""
                )

            val restored = provider(preferences, SwapProvider.NEAR).get().single()

            assertEquals("swap_asset_metadata_cache_v1", SwapAssetCacheProviderImpl.cacheKey(SwapProvider.NEAR))
            assertEquals(setOf("swap_asset_metadata_cache_v1"), preferences.keys)
            assertIs<NearSwapAsset>(restored)
            assertTrue(provider(preferences, SwapProvider.MAYA).get().isEmpty())
        }

    @Test
    fun eachProviderKeepsItsOwnCache() =
        runTest {
            val preferences = RecordingPreferenceProvider()
            val near = provider(preferences, SwapProvider.NEAR)
            val maya = provider(preferences, SwapProvider.MAYA)
            val nearAsset = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")
            val mayaAsset = SwapAssetTestFixture.asset(tokenTicker = "eth", chainTicker = "eth")

            near.store(listOf(nearAsset))
            maya.store(listOf(mayaAsset))

            val restoredNear = near.get().single()
            val restoredMaya = maya.get().single()
            assertEquals(nearAsset.assetId, restoredNear.assetId)
            assertIs<NearSwapAsset>(restoredNear)
            assertEquals(mayaAsset.assetId, restoredMaya.assetId)
            assertIs<SwapkitSwapAsset>(restoredMaya)
            assertEquals(
                setOf(
                    SwapAssetCacheProviderImpl.cacheKey(SwapProvider.NEAR),
                    SwapAssetCacheProviderImpl.cacheKey(SwapProvider.MAYA)
                ),
                preferences.keys
            )
        }

    /** Flashnet's assets are cached under their own key, restored as Flashnet's SwapKit assets. */
    @Test
    fun flashnetKeepsItsOwnCache() =
        runTest {
            val preferences = RecordingPreferenceProvider()
            val flashnet = provider(preferences, SwapProvider.FLASHNET)
            val asset = SwapAssetTestFixture.asset(tokenTicker = "sol", chainTicker = "sol")

            flashnet.store(listOf(asset))

            val restored = assertIs<SwapkitSwapAsset>(flashnet.get().single())
            assertEquals(SwapProvider.FLASHNET, restored.provider)
            assertEquals(
                "swap_asset_metadata_cache_flashnet_v1",
                SwapAssetCacheProviderImpl.cacheKey(SwapProvider.FLASHNET)
            )
            assertEquals(setOf("swap_asset_metadata_cache_flashnet_v1"), preferences.keys)
            assertTrue(provider(preferences, SwapProvider.MAYA).get().isEmpty())
        }

    private fun provider(
        preferences: RecordingPreferenceProvider,
        swapProvider: SwapProvider = SwapProvider.NEAR,
    ): SwapAssetCacheProviderImpl {
        val standardPreferenceProvider = mockk<StandardPreferenceProvider>()
        coEvery { standardPreferenceProvider() } returns preferences
        return SwapAssetCacheProviderImpl(
            swapProvider = swapProvider,
            standardPreferenceProvider = standardPreferenceProvider,
            tokenIconProvider = mockk(relaxed = true),
            tokenNameProvider = mockk(relaxed = true),
            blockchainProvider =
                mockk {
                    every { getBlockchain(any()) } answers {
                        SwapAssetTestFixture.blockchain(firstArg())
                    }
                }
        )
    }
}

private class RecordingPreferenceProvider(
    initialNearValue: String? = null
) : PreferenceProvider {
    private val values =
        mutableMapOf<String, String>().apply {
            if (initialNearValue != null) put(SwapAssetCacheProviderImpl.cacheKey(SwapProvider.NEAR), initialNearValue)
        }
    val keys: Set<String>
        get() = values.keys
    var writeCount = 0
        private set

    override suspend fun hasKey(key: PreferenceKey) = key.key in values

    override suspend fun putString(key: PreferenceKey, value: String?) {
        if (value == null) values.remove(key.key) else values[key.key] = value
        writeCount++
    }

    override suspend fun putStringSet(key: PreferenceKey, value: Set<String>?) = Unit

    override suspend fun putLong(key: PreferenceKey, value: Long?) = Unit

    override suspend fun getLong(key: PreferenceKey): Long? = null

    override suspend fun getString(key: PreferenceKey): String? = values[key.key]

    override suspend fun getStringSet(key: PreferenceKey): Set<String>? = null

    override fun observe(key: PreferenceKey): Flow<String?> = flowOf(values[key.key])

    override suspend fun remove(key: PreferenceKey) {
        values.remove(key.key)
    }

    override suspend fun clearPreferences(): Boolean {
        values.clear()
        return true
    }
}
