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

    /** Every short code Maya writes into a live memo, against the asset it stands for. */
    @Test
    fun everyLiveShortCodeNamesItsAsset() {
        mapOf(
            "a" to "ARB.ETH",
            "b" to "BTC.BTC",
            "c" to "MAYA.CACAO",
            "d" to "DASH.DASH",
            "e" to "ETH.ETH",
            "r" to "THOR.RUNE",
        ).forEach { (code, assetId) -> guard(memo = memo(asset = code), buyAssetId = assetId) }
    }

    @Test
    fun aShortCodeOfAnotherAssetIsRejected() {
        assertMismatch(SwapQuoteMismatchType.DESTINATION_ASSET) {
            guard(memo = memo(asset = "a"), buyAssetId = "ETH.ETH")
        }
    }

    /** Live memos name tokens by their bare `CHAIN.TICKER`, accepted while it names one catalog asset. */
    @Test
    fun everyLiveBareTokenIsAccepted() {
        LIVE_TOKEN_IDS.forEach { assetId ->
            guard(memo = memo(asset = assetId.substringBefore('-')), buyAssetId = assetId)
        }
    }

    @Test
    fun aBareTokenIsMatchedIgnoringCase() {
        guard(memo = memo(asset = "eth.usdc"), buyAssetId = ETH_USDC)
    }

    /** Two catalog assets under one `CHAIN.TICKER` make the bare form ambiguous: Maya picks the deepest pool. */
    @Test
    fun anAmbiguousBareTokenIsRejected() {
        assertMismatch(SwapQuoteMismatchType.DESTINATION_ASSET) {
            guard(
                memo = memo(asset = "ETH.USDC"),
                buyAssetId = ETH_USDC,
                catalog = CATALOG + "ETH.USDC-0X0000000000000000000000000000000000000BAD"
            )
        }
    }

    @Test
    fun aBareTokenOfAnotherTickerIsRejected() {
        assertMismatch(SwapQuoteMismatchType.DESTINATION_ASSET) {
            guard(memo = memo(asset = "ETH.USDT"), buyAssetId = ETH_USDC)
        }
    }

    @Test
    fun aBareTokenIsRejectedBeforeTheCatalogLoaded() {
        assertMismatch(SwapQuoteMismatchType.DESTINATION_ASSET) {
            guard(memo = memo(asset = "ETH.USDC"), buyAssetId = ETH_USDC, catalog = emptySet())
        }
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

    /** A destination only canonically equivalent to the requested one (KELVIN SIGN for `K`) is another address. */
    @Test
    fun aCanonicallyEquivalentDestinationIsRejected() {
        assertMismatch(SwapQuoteMismatchType.RECIPIENT_ADDRESS) {
            guard(memo = memo(destination = "bc1q\u212A"), destinationAddress = "bc1qK")
        }
    }

    /** A refund address only canonically equivalent to the requested one is another address. */
    @Test
    fun aCanonicallyEquivalentRefundIsRejected() {
        assertMismatch(SwapQuoteMismatchType.REFUND_ADDRESS) {
            guard(memo = memo(refund = "u1\u212A"), refundAddress = "u1K")
        }
    }

    /**
     * Both addresses are compared byte for byte: another case, surrounding or inner whitespace or a zero-width
     * character each name another address.
     */
    @Test
    fun theAddressesAreComparedByteForByte() {
        listOf(DESTINATION.uppercase(), " $DESTINATION", "$DESTINATION ", "bc1q destination", "$DESTINATION\u200B")
            .forEach { variant ->
                assertMismatch(SwapQuoteMismatchType.RECIPIENT_ADDRESS) { guard(memo = memo(destination = variant)) }
            }
        listOf(REFUND.uppercase(), " $REFUND", "$REFUND\t", "u1\u200Brefund").forEach { variant ->
            assertMismatch(SwapQuoteMismatchType.REFUND_ADDRESS) { guard(memo = memo(refund = variant)) }
        }
    }

    /** A composed accent never matches its decomposed form, on either address. */
    @Test
    fun aComposedAndADecomposedAccentAreDifferentAddresses() {
        assertMismatch(SwapQuoteMismatchType.RECIPIENT_ADDRESS) {
            guard(memo = memo(destination = "bc1qe\u0301"), destinationAddress = "bc1q\u00E9")
        }
        assertMismatch(SwapQuoteMismatchType.REFUND_ADDRESS) {
            guard(memo = memo(refund = "u1\u00E9"), refundAddress = "u1e\u0301")
        }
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

    /** A slippage floor that is not positive makes the quote unusable rather than a slippage mismatch. */
    @Test
    fun aNonPositiveFloorIsUnusableNotAMismatch() {
        assertFailsWith<SwapQuoteUnusableException> { guard(memo = memo(), minAmountOutFormatted = BigDecimal.ZERO) }
        assertFailsWith<SwapQuoteUnusableException> {
            guard(memo = memo(minOut = "0"), minAmountOutFormatted = BigDecimal("-1"))
        }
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

    /**
     * Flashnet's memo amount precision is unconfirmed, so even a memo naming the right asset, both addresses and a
     * limit that looks valid is unusable rather than checked against an assumed precision.
     */
    @Test
    fun aFlashnetMemoIsUnusableWhileItsMemoUnitsAreUnconfirmed() {
        assertFailsWith<SwapQuoteUnusableException> {
            guard(memo = memo(asset = "BTC.BTC"), config = SwapkitProviderConfig.FLASHNET, catalog = emptySet())
        }
    }

    /** A memo paying elsewhere is still a mismatch for Flashnet: the addresses are checked before the limit. */
    @Test
    fun aFlashnetMemoRefundingElsewhereIsStillAMismatch() {
        assertMismatch(SwapQuoteMismatchType.REFUND_ADDRESS) {
            guard(
                memo = memo(asset = "BTC.BTC", refund = "u1attacker"),
                config = SwapkitProviderConfig.FLASHNET,
                catalog = emptySet()
            )
        }
    }

    /**
     * Maya writes the limit in 1e8 base units whatever the asset's own decimals, so an 18-decimal asset's floor is
     * truncated to 1e8 units: the truncated floor less one unit passes, anything lower is rejected.
     */
    @Test
    fun aMayaLimitOfAnAssetWithMoreThanEightDecimalsIsComparedInOneE8Units() {
        val floor = BigDecimal("0.123456789012345678")
        guard(memo = memo(asset = "e", minOut = "12345678"), buyAssetId = "ETH.ETH", minAmountOutFormatted = floor)
        guard(memo = memo(asset = "e", minOut = "12345677"), buyAssetId = "ETH.ETH", minAmountOutFormatted = floor)
        assertMismatch(SwapQuoteMismatchType.SLIPPAGE_EXCEEDED) {
            guard(memo = memo(asset = "e", minOut = "12345676"), buyAssetId = "ETH.ETH", minAmountOutFormatted = floor)
        }
    }

    private fun guard(
        memo: String,
        buyAssetId: String = "BTC.BTC",
        catalog: Set<String> = CATALOG,
        config: SwapkitProviderConfig = SwapkitProviderConfig.MAYA,
        minAmountOutFormatted: BigDecimal = BigDecimal("0.00714956"),
        destinationAddress: String = DESTINATION,
        refundAddress: String = REFUND,
    ) = requireSwapkitMemoMatchesRequest(
        memo = memo,
        config = config,
        buyAssetId = buyAssetId,
        destinationAddress = destinationAddress,
        refundAddress = refundAddress,
        minAmountOutFormatted = minAmountOutFormatted,
        catalogAssetIds = catalog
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
}

private const val DESTINATION = "bc1qdestination"

private const val REFUND = "u1refund"

private const val ETH_USDC = "ETH.USDC-0XA0B86991C6218B36C1D19D4A2E9EB0CE3606EB48"

/** Token identifiers of the Maya catalog whose live memos named them by their bare `CHAIN.TICKER`. */
private val LIVE_TOKEN_IDS =
    listOf(
        ETH_USDC,
        "ETH.USDT-0XDAC17F958D2EE523A2206206994597C13D831EC7",
        "ETH.WSTETH-0X7F39C581F595B53C5CB19BD0B3F8DA6C935E2CA0",
        "ARB.USDC-0XAF88D065E77C8CC2239327C5EDB3A432268E5831",
        "ARB.GLD-0XAFD091F140C21770F4E5D53D26B2859AE97555AA",
        "ARB.YUM-0X9F41B34F42058A7B74672055A5FAE22C4B113FD1",
    )

private val CATALOG =
    setOf("ARB.ETH", "BTC.BTC", "DASH.DASH", "ETH.ETH", "THOR.RUNE", "ZEC.ZEC") + LIVE_TOKEN_IDS
