package co.electriccoin.zcash.ui.common.serialization

import co.electriccoin.zcash.ui.common.datasource.describedSwap
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackLegDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackStatus
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackType
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * [SwapkitTrackTypeSerializer] and [SwapkitTrackStatusSerializer] read every value SwapKit documents, in the
 * lowercase it returns, and never fail a `/track` response over a value they do not know: an unknown one decodes
 * to `UNKNOWN`, a missing, null or blank one to null.
 */
class SwapkitTrackSerializerTest {
    @Test
    fun everyKnownTypeDecodesFromItsApiValue() {
        assertEquals(SwapkitTrackType.SWAP, type("\"swap\""))
        assertEquals(SwapkitTrackType.NATIVE_SEND, type("\"native_send\""))
        assertEquals(SwapkitTrackType.UNKNOWN, type("\"unknown\""))
    }

    @Test
    fun everyKnownStatusDecodesFromItsApiValue() {
        mapOf(
            "not_started" to SwapkitTrackStatus.NOT_STARTED,
            "pending" to SwapkitTrackStatus.PENDING,
            "swapping" to SwapkitTrackStatus.SWAPPING,
            "completed" to SwapkitTrackStatus.COMPLETED,
            "refunded" to SwapkitTrackStatus.REFUNDED,
            "failed" to SwapkitTrackStatus.FAILED,
            "unknown" to SwapkitTrackStatus.UNKNOWN,
        ).forEach { (apiValue, expected) ->
            assertEquals(expected, status("\"$apiValue\""), apiValue)
            assertEquals(expected, trackingStatus("\"$apiValue\""), apiValue)
        }
    }

    @Test
    fun anUnknownValueDecodesToUnknown() {
        assertEquals(SwapkitTrackType.UNKNOWN, type("\"contract_call\""))
        assertEquals(SwapkitTrackStatus.UNKNOWN, status("\"settling\""))
        assertEquals(SwapkitTrackStatus.UNKNOWN, status("7"))
    }

    @Test
    fun anotherCaseOrSurroundingSpaceStillDecodes() {
        assertEquals(SwapkitTrackType.NATIVE_SEND, type("\"NATIVE_SEND\""))
        assertEquals(SwapkitTrackStatus.COMPLETED, status("\" Completed \""))
    }

    @Test
    fun aMissingNullOrBlankValueDecodesToNull() {
        val missing = Json.decodeFromString<SwapkitTrackResponseDto>("{}")
        assertNull(missing.type)
        assertNull(missing.status)
        assertNull(missing.trackingStatus)
        assertNull(type("null"))
        assertNull(status("null"))
        assertNull(type("\"\""))
        assertNull(status("\" \""))
    }

    /** An empty `fromAmount` decodes rather than failing the answer, which then describes only the deposit. */
    @Test
    fun anEmptyFromAmountDecodesAsADepositOnlyAnswer() {
        val response = Json.decodeFromString<SwapkitTrackResponseDto>("""{"fromAmount": ""}""")

        assertNull(response.fromAmount)
        assertNull(response.describedSwap(destinationAssetId = "BTC.BTC"))
    }

    /**
     * A whole answer mixing an unknown type, a blank status, an unknown tracking status, a blank amount and a leg of
     * blank, unknown and null values decodes rather than failing the lookup.
     */
    @Test
    fun aWholeAnswerOfUnknownAndBlankValuesDecodes() {
        val response =
            Json.decodeFromString<SwapkitTrackResponseDto>(
                """
                { "type": "somethingNew", "status": "", "trackingStatus": "weird", "fromAmount": "",
                  "legs": [ { "type": "", "status": "futureStatus", "toAmount": null } ] }
                """.trimIndent()
            )

        assertEquals(SwapkitTrackType.UNKNOWN, response.type)
        assertNull(response.status)
        assertEquals(SwapkitTrackStatus.UNKNOWN, response.trackingStatus)
        assertNull(response.fromAmount)
        val leg = assertNotNull(response.legs).single()
        assertNull(leg.type)
        assertEquals(SwapkitTrackStatus.UNKNOWN, leg.status)
        assertNull(leg.toAmount)
        assertNull(response.describedSwap(destinationAssetId = "BTC.BTC"))
    }

    @Test
    fun aLegDecodesItsTypeAndStatuses() {
        val leg =
            Json.decodeFromString<SwapkitTrackLegDto>(
                """{"type":"native_send","status":"completed","trackingStatus":"whatever"}"""
            )

        assertEquals(SwapkitTrackType.NATIVE_SEND, leg.type)
        assertEquals(SwapkitTrackStatus.COMPLETED, leg.status)
        assertEquals(SwapkitTrackStatus.UNKNOWN, leg.trackingStatus)
    }

    @Test
    fun aValueEncodesAsItsApiValue() {
        val encoded =
            Json.encodeToString(
                SwapkitTrackResponseDto(type = SwapkitTrackType.NATIVE_SEND, status = SwapkitTrackStatus.NOT_STARTED)
            )

        assertEquals(
            SwapkitTrackResponseDto(type = SwapkitTrackType.NATIVE_SEND, status = SwapkitTrackStatus.NOT_STARTED),
            Json.decodeFromString<SwapkitTrackResponseDto>(encoded)
        )
    }

    private fun type(json: String) = Json.decodeFromString<SwapkitTrackResponseDto>("""{"type":$json}""").type

    private fun status(json: String) = Json.decodeFromString<SwapkitTrackResponseDto>("""{"status":$json}""").status

    private fun trackingStatus(json: String) =
        Json.decodeFromString<SwapkitTrackResponseDto>("""{"trackingStatus":$json}""").trackingStatus
}
