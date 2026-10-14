package co.electriccoin.zcash.ui.common.datasource

import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchType
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/**
 * The swap memo alone instructs Maya, so [requireSwapkitMemoMatchesRequest] must reject any memo that would buy
 * another asset, pay or refund another address, or accept less than the quoted slippage floor.
 */
class SwapkitSwapMemoTest {
    @Test
    fun aMemoMatchingTheRequestPasses() {
        guard(memo = memo())
    }

    @Test
    fun theFullAssetIdentifierIsAccepted() {
        guard(memo = memo(asset = "BTC.BTC"))
    }

    @Test
    fun aShortenedTokenContractIsAccepted() {
        guard(
            memo = memo(asset = "ETH.USDC-EB48"),
            buyAssetId = "ETH.USDC-0XA0B86991C6218B36C1D19D4A2E9EB0CE3606EB48"
        )
    }

    @Test
    fun anotherAssetIsRejected() {
        assertMismatch(SwapQuoteMismatchType.DESTINATION_ASSET) { guard(memo = memo(asset = "e")) }
    }

    @Test
    fun anotherDestinationIsRejected() {
        assertMismatch(SwapQuoteMismatchType.RECIPIENT_ADDRESS) { guard(memo = memo(destination = "bc1qattacker")) }
    }

    @Test
    fun anotherRefundAddressIsRejected() {
        assertMismatch(SwapQuoteMismatchType.REFUND_ADDRESS) { guard(memo = memo(refund = "u1attacker")) }
    }

    @Test
    fun aMissingRefundAddressIsRejected() {
        assertMismatch(SwapQuoteMismatchType.REFUND_ADDRESS) {
            guard(memo = "=:b:$DESTINATION:714956/3/0:_/nc:15/0")
        }
    }

    @Test
    fun aLimitBelowTheSlippageFloorIsRejected() {
        assertMismatch(SwapQuoteMismatchType.SLIPPAGE_EXCEEDED) { guard(memo = memo(minOut = "700000")) }
    }

    @Test
    fun aZeroLimitIsRejected() {
        assertMismatch(SwapQuoteMismatchType.SLIPPAGE_EXCEEDED) { guard(memo = memo(minOut = "0")) }
    }

    /** The floor 0.00714956 BTC is 714956 base units; one unit of rounding by the provider is tolerated. */
    @Test
    fun oneBaseUnitOfRoundingIsTolerated() {
        guard(memo = memo(minOut = "714955"))
        assertMismatch(SwapQuoteMismatchType.SLIPPAGE_EXCEEDED) { guard(memo = memo(minOut = "714954")) }
    }

    @Test
    fun aMemoThatIsNotASwapIsUnusable() {
        assertFailsWith<SwapQuoteUnusableException> { guard(memo = "+:ZEC.ZEC") }
        assertFailsWith<SwapQuoteUnusableException> { guard(memo = "=:b") }
    }

    @Test
    fun theMemoIsParsed() {
        val parsed = parseSwapkitSwapMemo(memo())

        assertEquals("b", parsed?.asset)
        assertEquals(DESTINATION, parsed?.destination)
        assertEquals(REFUND, parsed?.refund)
        assertEquals(BigDecimal("714956"), parsed?.minAmountOut)
        assertNull(parseSwapkitSwapMemo("=:b:$DESTINATION:notanumber"))
    }

    private fun guard(
        memo: String,
        buyAssetId: String = "BTC.BTC",
    ) = requireSwapkitMemoMatchesRequest(
        memo = memo,
        config = SwapkitProviderConfig.MAYA,
        buyAssetId = buyAssetId,
        destinationAddress = DESTINATION,
        refundAddress = REFUND,
        minAmountOutFormatted = BigDecimal("0.00714956")
    )

    private fun memo(
        asset: String = "b",
        destination: String = DESTINATION,
        refund: String = REFUND,
        minOut: String = "714956",
    ) = "=:$asset:$destination/$refund:$minOut/3/0:_/nc:15/0"

    private fun assertMismatch(type: SwapQuoteMismatchType, block: () -> Unit) {
        val rejection = assertFailsWith<SwapQuoteMismatchException.Rejected> { block() }
        assertEquals(type, rejection.type)
    }

    private companion object {
        const val DESTINATION = "bc1qdestination"
        const val REFUND = "u1refund"
    }
}
