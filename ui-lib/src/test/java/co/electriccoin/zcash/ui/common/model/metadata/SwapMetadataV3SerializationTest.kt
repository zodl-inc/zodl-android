package co.electriccoin.zcash.ui.common.model.metadata

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.model.SwapStatus
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The swap tracking fields are additive: a record written before they existed still decodes, a record without
 * them encodes exactly as before, and a Maya record is keyed by its deposit transaction while a NEAR record keeps
 * its deposit address.
 */
class SwapMetadataV3SerializationTest {
    @Test
    fun aRecordWrittenBeforeTheTrackingFieldsStillDecodes() {
        val record = Json.decodeFromString<SwapMetadataV3>(LEGACY_RECORD)

        assertEquals("t1neardeposit", record.depositAddress)
        assertEquals("near", record.provider)
        assertEquals(Zatoshi(1000), record.totalFees)
        assertEquals(SwapStatus.PENDING, record.status)
        assertNull(record.depositTxId)
        assertNull(record.chainId)
        assertNull(record.swapId)
        assertNull(record.slippage)
        assertNull(record.deadline)
        assertNull(record.affiliateFee)
        assertNull(record.amountInFormatted)
        assertNull(record.destinationAddress)
        assertNull(record.refundAddress)
        assertNull(record.amountInUsd)
        assertNull(record.amountOutUsd)
        assertNull(record.fromAssetId)
        assertNull(record.toAssetId)
        assertNull(record.quotedAmountOutFormatted)
        assertNull(record.refundedAmountFormatted)
        assertEquals("t1neardeposit", record.swapKey)
    }

    @Test
    fun aRecordWithoutTrackingFieldsEncodesNoneOfThem() {
        val encoded = Json.encodeToString(Json.decodeFromString<SwapMetadataV3>(LEGACY_RECORD))

        listOf(
            "depositTxId",
            "chainId",
            "swapId",
            "slippage",
            "deadline",
            "affiliateFee",
            "amountInFormatted",
            "destinationAddress",
            "refundAddress",
            "amountInUsd",
            "amountOutUsd",
            "fromAssetId",
            "toAssetId",
            "quotedAmountOutFormatted",
            "refundedAmountFormatted",
            "swapKey"
        ).forEach {
            assertFalse(encoded.contains("\"$it\""), "$it must not be written: $encoded")
        }
    }

    @Test
    fun theTrackingFieldsRoundTrip() {
        val record =
            Json
                .decodeFromString<SwapMetadataV3>(LEGACY_RECORD)
                .copy(
                    provider = "maya",
                    depositAddress = "u1mayavault",
                    depositTxId = "deposittxid",
                    chainId = "zcash",
                    swapId = "swap-id",
                    slippage = BigDecimal("2"),
                    deadline = Instant.ofEpochMilli(1_800_000_000_000),
                    affiliateFee = BigDecimal("0.001"),
                    amountInFormatted = BigDecimal("0.1"),
                    destinationAddress = "bc1qdestination",
                    refundAddress = "u1refund",
                    amountInUsd = BigDecimal("3.25"),
                    amountOutUsd = BigDecimal("3.1"),
                    fromAssetId = "ZEC.ZEC",
                    toAssetId = "ETH.USDC-0XA0B86991C6218B36C1D19D4A2E9EB0CE3606EB48",
                    quotedAmountOutFormatted = BigDecimal("0.007"),
                    refundedAmountFormatted = BigDecimal("0.0987"),
                )

        assertEquals(record, Json.decodeFromString<SwapMetadataV3>(Json.encodeToString(record)))
    }

    /** The refund address and the quote-time USD values are written under their own names. */
    @Test
    fun theRefundAddressAndQuoteUsdValuesAreWrittenByName() {
        val encoded =
            Json.encodeToString(
                Json.decodeFromString<SwapMetadataV3>(LEGACY_RECORD).copy(
                    refundAddress = "u1refund",
                    amountInUsd = BigDecimal("3.25"),
                    amountOutUsd = BigDecimal("3.1"),
                )
            )

        listOf("refundAddress", "amountInUsd", "amountOutUsd").forEach {
            assertTrue(encoded.contains("\"$it\""), "$it must be written: $encoded")
        }
    }

    /** The asset identifiers and the quoted amount received are written under their own names. */
    @Test
    fun theAssetIdentifiersAndQuotedAmountAreWrittenByName() {
        val encoded =
            Json.encodeToString(
                Json.decodeFromString<SwapMetadataV3>(LEGACY_RECORD).copy(
                    fromAssetId = "ZEC.ZEC",
                    toAssetId = "BTC.BTC",
                    quotedAmountOutFormatted = BigDecimal("0.007"),
                    refundedAmountFormatted = BigDecimal("0.0987"),
                )
            )

        listOf("fromAssetId", "toAssetId", "quotedAmountOutFormatted", "refundedAmountFormatted").forEach {
            assertTrue(encoded.contains("\"$it\""), "$it must be written: $encoded")
        }
    }

    @Test
    fun aSwapToASharedDepositAddressIsKeyedByItsTransaction() {
        assertEquals("deposittxid", swapMetadataKey("maya", "u1mayavault", "deposittxid"))
        assertEquals("u1mayavault", swapMetadataKey("maya", "u1mayavault", null))
        assertEquals("t1neardeposit", swapMetadataKey("near", "t1neardeposit", "deposittxid"))
    }

    private companion object {
        val LEGACY_RECORD =
            """
            {
              "depositAddress": "t1neardeposit",
              "provider": "near",
              "totalFees": 1000,
              "totalUSDFees": "0.5",
              "lastUpdated": 1700000000000,
              "fromAsset": "zec.zec",
              "toAsset": "btc.btc",
              "exactInput": true,
              "status": "PENDING",
              "amountOutFormatted": "1.23"
            }
            """.trimIndent()
    }
}
