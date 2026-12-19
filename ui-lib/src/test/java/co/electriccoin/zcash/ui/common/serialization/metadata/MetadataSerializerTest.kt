package co.electriccoin.zcash.ui.common.serialization.metadata

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.model.metadata.MetadataSimpleSwapAssetV3
import co.electriccoin.zcash.ui.common.model.metadata.MetadataV3
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [MetadataSerializer] reads a metadata file carrying keys it does not know, as written by a newer app version or
 * another wallet, instead of failing the whole file, and writes exactly what the default [Json] writes.
 */
class MetadataSerializerTest {
    private val serializer = MetadataSerializer()

    @Test
    fun aV3FileWithUnknownKeysDecodes() {
        val metadata =
            decode(
                """
                {
                  "version": 3,
                  "lastUpdated": 1700000000000,
                  "futureTopLevel": {"nested": [1, 2, 3]},
                  "accountMetadata": {
                    "bookmarked": [],
                    "read": ["tx1"],
                    "annotations": [],
                    "swaps": {
                      "swapIds": [
                        {
                          "depositAddress": "deposit",
                          "provider": "maya",
                          "totalFees": 1000,
                          "totalUSDFees": "0.5",
                          "lastUpdated": 1700000000000,
                          "fromAsset": "zec.zec",
                          "toAsset": "usdc.eth",
                          "exactInput": true,
                          "status": null,
                          "amountOutFormatted": "1.25",
                          "futureSwapField": "ignored"
                        }
                      ],
                      "lastUsedAssetHistory": []
                    }
                  }
                }
                """
            )

        assertEquals(Instant.ofEpochMilli(1_700_000_000_000), metadata.lastUpdated)
        assertEquals(listOf("tx1"), metadata.accountMetadata.read)
        val swaps = metadata.accountMetadata.swaps
        val swap = swaps.swapIds.single()
        assertEquals("deposit", swap.depositAddress)
        assertEquals("maya", swap.provider)
        assertEquals(Zatoshi(1000), swap.totalFees)
        assertEquals(BigDecimal("0.5"), swap.totalFeesUsd)
        assertEquals(MetadataSimpleSwapAssetV3(token = "usdc", chain = "eth"), swap.toAsset)
        assertEquals(BigDecimal("1.25"), swap.amountOutFormatted)
    }

    @Test
    fun encodingMatchesTheDefaultJson() {
        val metadata =
            decode(
                """
                {
                  "version": 3,
                  "lastUpdated": 1700000000000,
                  "accountMetadata": {"bookmarked": [], "read": [], "annotations": []}
                }
                """
            )
        val output = ByteArrayOutputStream()

        serializer.serialize(output, metadata)

        assertEquals(Json.encodeToString(MetadataV3.serializer(), metadata), output.toString(Charsets.UTF_8.name()))
    }

    private fun decode(json: String) = serializer.deserialize(json.trimIndent().byteInputStream())
}
