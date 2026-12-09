package co.electriccoin.zcash.ui.common.datasource

import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import io.ktor.client.plugins.ResponseException
import java.math.BigDecimal

interface SwapDataSource {
    @Throws(ResponseException::class)
    suspend fun getSupportedTokens(): List<SwapAsset>

    /**
     * Requests a quote from the swap provider.
     *
     * Throws [GiftCardAddressNotAllowedException], before anything is sent to the provider, when [refundAddress] or
     * [destinationAddress] is a gift card link.
     */
    @Throws(ResponseException::class, QuoteLowAmountException::class, GiftCardAddressNotAllowedException::class)
    suspend fun requestQuote(
        swapMode: SwapMode,
        amount: BigDecimal,
        refundAddress: String,
        originAsset: SwapAsset,
        destinationAddress: String,
        destinationAsset: SwapAsset,
        slippage: BigDecimal,
        affiliateAddress: String
    ): SwapQuote

    @Throws(ResponseException::class)
    suspend fun submitDepositTransaction(txHash: String, depositAddress: String)

    /**
     * Looks up the status of the persisted swap [swapMetadata] by its deposit address, which the provider gives
     * every swap of its own.
     */
    @Throws(ResponseException::class, AssetNotFoundException::class)
    suspend fun checkSwapStatus(
        swapMetadata: TransactionSwapMetadata,
        supportedTokens: List<SwapAsset>
    ): SwapQuoteStatus
}

class QuoteLowAmountException(
    val asset: SwapAsset,
    val amount: BigDecimal?,
    val amountFormatted: BigDecimal?
) : Exception()

/**
 * A gift card link was given as a swap's recipient or refund address. The link carries the card's spending key in its
 * fragment, so it must never reach a swap provider. The message deliberately names neither the link nor any address.
 */
class GiftCardAddressNotAllowedException : Exception("A gift card link cannot be used as a swap address")

/** No route serves the requested pair at the requested amount. */
class SwapRouteNotFoundException(
    cause: Throwable? = null
) : Exception("No swap route was found", cause)

/** The provider rejected one of the addresses of the request; [code] is its error code. */
class SwapAddressRejectedException(
    val code: String,
    cause: Throwable? = null
) : Exception("The swap provider rejected an address ($code)", cause)

/**
 * The provider answered with a quote that cannot be executed safely, such as one without a deposit target or
 * with a deposit memo that cannot be checked. The quote is never offered.
 */
class SwapQuoteUnusableException(
    reason: String
) : Exception("The swap quote cannot be used: $reason")

/** No provider serves the selected pair in the requested direction. */
class SwapPairUnsupportedException : Exception("No swap provider serves this pair")

/**
 * The quote's deadline passed before its deposit was signed or broadcast; the swap has to be quoted again. [mode] is
 * the quote's, so the failure names a swap or a payment.
 */
class SwapQuoteExpiredException(
    val mode: SwapMode
) : Exception("The swap quote has expired")

class AssetNotFoundException(
    tokenId: String
) : Exception("Token $tokenId not found")

/** The provider refused the swap because its amount exceeds what the provider's pools can take at once. */
class SwapSizeExceededException(
    cause: Throwable? = null
) : Exception("The swap amount exceeds the provider's limit", cause)

/** The provider refused the request because too many were made in a short time. */
class SwapRateLimitedException(
    cause: Throwable? = null
) : Exception("The swap provider rate-limited the request", cause)

/** The provider did not answer a quote request in time while another provider already offered a quote. */
class SwapQuoteTimeoutException : Exception("The swap provider did not answer in time")

/**
 * The deposit proposal does not pay the swap quote currently selected, so it is never signed or broadcast. [mode] is
 * the proposal's quote's, so the failure names a swap or a payment.
 */
class SwapProposalStaleException(
    val mode: SwapMode
) : Exception("The deposit proposal does not pay the selected swap quote")
