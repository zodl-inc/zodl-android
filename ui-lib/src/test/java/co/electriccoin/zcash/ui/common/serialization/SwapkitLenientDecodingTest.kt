package co.electriccoin.zcash.ui.common.serialization

import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitPriceDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitRouteDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTokensResponseDto
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * [LenientBigDecimalSerializer] and the SwapKit DTOs, as iOS decodes them: a number arrives as a JSON string or a
 * JSON number, and a blank, non-numeric or absurdly large one decodes to null instead of failing the whole response.
 */
class SwapkitLenientDecodingTest {
    @Test
    fun anAmountDecodesFromAStringOrANumber() {
        assertEquals(BigDecimal("99.01"), price("\"99.01\""))
        assertEquals(BigDecimal("35.1"), price("35.1"))
        assertEquals(BigDecimal("2"), price("\" 2 \""))
    }

    @Test
    fun aBlankNullOrNonNumericAmountDecodesToNull() {
        assertNull(price("\"\""))
        assertNull(price("null"))
        assertNull(price("\"n/a\""))
        assertNull(price("\"NaN\""))
        assertNull(price("true"))
    }

    /** A number with more than forty digits of precision or scale decodes to null, so it can never be expanded. */
    @Test
    fun anAbsurdlyLargeOrPreciseNumberDecodesToNull() {
        assertNull(price("\"1e1000000000\""))
        assertNull(price("1e41"))
        assertNull(price("\"1e-41\""))
        assertNull(price("\"1.${"1".repeat(40)}\""))
        assertEquals(BigDecimal("1E+40"), price("1e40"))
    }

    /** A route whose amounts are blank or not numbers still decodes, with those amounts unset. */
    @Test
    fun aRouteWithUnreadableAmountsStillDecodes() {
        val route =
            Json.decodeFromString<SwapkitRouteDto>(
                """
                {"routeId":"r","sellAsset":"ZEC.ZEC","buyAsset":"BTC.BTC","sellAmount":"",
                 "expectedBuyAmount":"abc","expectedBuyAmountMaxSlippage":"0.00714956"}
                """.trimIndent()
            )

        assertNull(route.sellAmount)
        assertNull(route.expectedBuyAmount)
        assertEquals(BigDecimal("0.00714956"), route.expectedBuyAmountMaxSlippage)
    }

    /** A route without amounts decodes: they are optional, as `/v3/swap` may carry them instead. */
    @Test
    fun aRouteWithoutAmountsDecodes() {
        val route =
            Json.decodeFromString<SwapkitRouteDto>("""{"routeId":"r","sellAsset":"ZEC.ZEC","buyAsset":"BTC.BTC"}""")

        assertNull(route.sellAmount)
        assertNull(route.expectedBuyAmount)
    }

    @Test
    fun aSwapWithAnUnreadableExpirationStillDecodes() {
        val swap = Json.decodeFromString<SwapkitSwapResponseDto>("""{"swapId":"s","expiration":"soon"}""")

        assertEquals("s", swap.swapId)
        assertNull(swap.expiration)
    }

    /** A token without a chain decodes: the chain is read from its identifier. */
    @Test
    fun aTokenWithoutAChainDecodes() {
        val tokens =
            Json.decodeFromString<SwapkitTokensResponseDto>("""{"tokens":[{"identifier":"BTC.BTC","decimals":8}]}""")

        assertEquals("BTC.BTC", tokens.tokens.single().identifier)
        assertNull(tokens.tokens.single().chain)
    }

    private fun price(json: String): BigDecimal? =
        Json.decodeFromString<SwapkitPriceDto>("""{"identifier":"ZEC.ZEC","price_usd":$json}""").priceUsd
}
