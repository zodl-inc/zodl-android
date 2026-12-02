@file:OptIn(ExperimentalSerializationApi::class)

package co.electriccoin.zcash.ui.common.model.swapkit

import co.electriccoin.zcash.ui.common.serialization.LenientBigDecimalSerializer
import co.electriccoin.zcash.ui.common.serialization.SwapkitTrackStatusSerializer
import co.electriccoin.zcash.ui.common.serialization.SwapkitTrackTypeSerializer
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonIgnoreUnknownKeys
import java.math.BigDecimal

/** Response of `GET /tokens?provider=<namespace>`. */
@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitTokensResponseDto(
    @SerialName("provider") val provider: String? = null,
    @SerialName("tokens") val tokens: List<SwapkitTokenDto> = emptyList(),
)

@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitTokenDto(
    @SerialName("chain") val chain: String? = null,
    @SerialName("chainId") val chainId: String? = null,
    @SerialName("ticker") val ticker: String? = null,
    @SerialName("identifier") val identifier: String,
    @SerialName("symbol") val symbol: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("decimals") val decimals: Int,
    @SerialName("logoURI") val logoURI: String? = null,
    @SerialName("coingeckoId") val coingeckoId: String? = null,
)

/** Request body of `POST /price`; the response is a JSON array of [SwapkitPriceDto]. */
@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitPriceRequestDto(
    @SerialName("tokens") val tokens: List<SwapkitPriceTokenRefDto>,
    @SerialName("metadata") val metadata: Boolean,
)

@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitPriceTokenRefDto(
    @SerialName("identifier") val identifier: String,
)

@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitPriceDto(
    @SerialName("identifier") val identifier: String,
    @SerialName("provider") val provider: String? = null,
    @SerialName("price_usd")
    @Serializable(LenientBigDecimalSerializer::class)
    val priceUsd: BigDecimal? = null,
    @SerialName("timestamp") val timestamp: Long? = null,
)

/** Request body of `POST /v3/quote`. */
@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitQuoteRequestDto(
    @SerialName("sellAsset") val sellAsset: String,
    @SerialName("buyAsset") val buyAsset: String,
    @SerialName("sellAmount") val sellAmount: String,
    @SerialName("slippage") val slippage: Double? = null,
    @SerialName("providers") val providers: List<String>? = null,
    /**
     * Binds the route to real addresses at quote time: `/v3/swap` rejects a route built without them with
     * `500 invalidRoute` (`{sourceAddress}`). Optional, omit for pure price discovery.
     */
    @SerialName("sourceAddress") val sourceAddress: String? = null,
    @SerialName("destinationAddress") val destinationAddress: String? = null,
)

@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitQuoteResponseDto(
    @SerialName("routes") val routes: List<SwapkitRouteDto> = emptyList(),
    @SerialName("error") val error: String? = null,
)

@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitRouteDto(
    @SerialName("routeId") val routeId: String,
    @SerialName("providers") val providers: List<String> = emptyList(),
    @SerialName("sellAsset") val sellAsset: String,
    @SerialName("buyAsset") val buyAsset: String,
    /** Optional like every amount here: `/v3/swap`'s own amount, when present, is used ahead of it. */
    @SerialName("sellAmount")
    @Serializable(LenientBigDecimalSerializer::class)
    val sellAmount: BigDecimal? = null,
    @SerialName("expectedBuyAmount")
    @Serializable(LenientBigDecimalSerializer::class)
    val expectedBuyAmount: BigDecimal? = null,
    @SerialName("expectedBuyAmountMaxSlippage")
    @Serializable(LenientBigDecimalSerializer::class)
    val expectedBuyAmountMaxSlippage: BigDecimal? = null,
    @SerialName("fees") val fees: List<SwapkitFeeDto> = emptyList(),
    @SerialName("meta") val meta: SwapkitMetaDto? = null,
)

@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitFeeDto(
    @SerialName("type") val type: String? = null,
    @SerialName("amount")
    @Serializable(LenientBigDecimalSerializer::class)
    val amount: BigDecimal? = null,
    @SerialName("asset") val asset: String? = null,
    @SerialName("chain") val chain: String? = null,
    @SerialName("protocol") val protocol: String? = null,
)

@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitMetaDto(
    @SerialName("assets") val assets: List<SwapkitMetaAssetDto> = emptyList(),
    @SerialName("affiliateFee") val affiliateFee: Double? = null,
    @SerialName("tags") val tags: List<String> = emptyList(),
)

@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitMetaAssetDto(
    @SerialName("asset") val asset: String,
    @SerialName("price")
    @Serializable(LenientBigDecimalSerializer::class)
    val price: BigDecimal? = null,
    @SerialName("image") val image: String? = null,
)

/** Request body of `POST /v3/swap`. */
@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitSwapRequestDto(
    @SerialName("routeId") val routeId: String,
    @SerialName("sourceAddress") val sourceAddress: String,
    @SerialName("destinationAddress") val destinationAddress: String,
    /** Zodl skips the PSBT/balance work it cannot do for shielded Zcash; it builds the deposit itself. */
    @SerialName("disableBuildTx") val disableBuildTx: Boolean = true,
    @SerialName("disableBalanceCheck") val disableBalanceCheck: Boolean = true,
)

/**
 * Response of `POST /v3/swap`. For a shielded Zcash source ([txHint] `transferWithMemo`) the deposit is one
 * transaction with two outputs: the value, [sellAmount], paid to the provider's shared transparent vault
 * [inboundAddress] without a memo, and a zero-valued shielded note to [shieldedMemo]`.unifiedAddress` carrying
 * [memo]. The provider skips a shielded deposit without a nonzero transparent output to the vault. No `tx` is
 * returned for a unified source.
 */
@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitSwapResponseDto(
    @SerialName("swapId") val swapId: String? = null,
    @SerialName("routeId") val routeId: String? = null,
    @SerialName("targetAddress") val targetAddress: String? = null,
    @SerialName("inboundAddress") val inboundAddress: String? = null,
    @SerialName("memo") val memo: String? = null,
    @SerialName("shieldedMemo") val shieldedMemo: SwapkitShieldedMemoDto? = null,
    @SerialName("txHint") val txHint: String? = null,
    /** Epoch seconds after which the provider no longer honours the deposit (about 75 minutes out). */
    @SerialName("expiration")
    @Serializable(LenientBigDecimalSerializer::class)
    val expiration: BigDecimal? = null,
    @SerialName("sellAmount")
    @Serializable(LenientBigDecimalSerializer::class)
    val sellAmount: BigDecimal? = null,
    @SerialName("expectedBuyAmount")
    @Serializable(LenientBigDecimalSerializer::class)
    val expectedBuyAmount: BigDecimal? = null,
    @SerialName("expectedBuyAmountMaxSlippage")
    @Serializable(LenientBigDecimalSerializer::class)
    val expectedBuyAmountMaxSlippage: BigDecimal? = null,
    @SerialName("fees") val fees: List<SwapkitFeeDto>? = null,
    @SerialName("meta") val meta: SwapkitMetaDto? = null,
)

/**
 * The shielded memo target of a swap from a shielded Zcash source: the provider's unified address, which receives
 * the zero-valued note carrying the swap memo, never the value.
 */
@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitShieldedMemoDto(
    @SerialName("unifiedAddress") val unifiedAddress: String? = null,
)

/**
 * Request body of `POST /track`, keyed by the deposit transaction. A deposit address cannot key it: the
 * provider's vault is shared by every swap, and `/track` answers `depositChannelNotFound` for it.
 */
@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitTrackRequestDto(
    @SerialName("hash") val hash: String,
    @SerialName("chainId") val chainId: String,
)

/**
 * Response of `POST /track`. Until the provider has observed the deposit, SwapKit answers with the deposit
 * transaction alone: [type] `native_send`, both assets the sell asset and `-1` amounts, its [status] that of the
 * deposit transaction rather than of the swap. Only a response that describes the swap to the destination asset,
 * at the top level or in a leg of [legs], reports the swap's state.
 */
@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitTrackResponseDto(
    @SerialName("chainId") val chainId: String? = null,
    @SerialName("hash") val hash: String? = null,
    @SerialName("type")
    @Serializable(SwapkitTrackTypeSerializer::class)
    val type: SwapkitTrackType? = null,
    @SerialName("status")
    @Serializable(SwapkitTrackStatusSerializer::class)
    val status: SwapkitTrackStatus? = null,
    @SerialName("trackingStatus")
    @Serializable(SwapkitTrackStatusSerializer::class)
    val trackingStatus: SwapkitTrackStatus? = null,
    @SerialName("fromAsset") val fromAsset: String? = null,
    @SerialName("fromAmount")
    @Serializable(LenientBigDecimalSerializer::class)
    val fromAmount: BigDecimal? = null,
    @SerialName("fromAddress") val fromAddress: String? = null,
    @SerialName("toAsset") val toAsset: String? = null,
    @SerialName("toAmount")
    @Serializable(LenientBigDecimalSerializer::class)
    val toAmount: BigDecimal? = null,
    @SerialName("toAddress") val toAddress: String? = null,
    @SerialName("legs") val legs: List<SwapkitTrackLegDto>? = null,
)

/** One hop of a tracked swap, in the order the hops run. */
@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitTrackLegDto(
    @SerialName("type")
    @Serializable(SwapkitTrackTypeSerializer::class)
    val type: SwapkitTrackType? = null,
    @SerialName("status")
    @Serializable(SwapkitTrackStatusSerializer::class)
    val status: SwapkitTrackStatus? = null,
    @SerialName("trackingStatus")
    @Serializable(SwapkitTrackStatusSerializer::class)
    val trackingStatus: SwapkitTrackStatus? = null,
    @SerialName("fromAsset") val fromAsset: String? = null,
    @SerialName("fromAmount")
    @Serializable(LenientBigDecimalSerializer::class)
    val fromAmount: BigDecimal? = null,
    @SerialName("toAsset") val toAsset: String? = null,
    @SerialName("toAmount")
    @Serializable(LenientBigDecimalSerializer::class)
    val toAmount: BigDecimal? = null,
    @SerialName("toAddress") val toAddress: String? = null,
)

/**
 * The `type` of a `/track` response or leg. [SWAP] describes a swap; [NATIVE_SEND] a plain send, such as the
 * deposit alone before the provider has observed it. A type this app does not know decodes to [UNKNOWN].
 */
enum class SwapkitTrackType(
    val apiValue: String
) {
    SWAP("swap"),
    NATIVE_SEND("native_send"),
    UNKNOWN("unknown")
}

/**
 * The `status` or `trackingStatus` of a `/track` response or leg. A status this app does not know decodes to
 * [UNKNOWN], as does SwapKit's own `unknown`.
 */
enum class SwapkitTrackStatus(
    val apiValue: String
) {
    NOT_STARTED("not_started"),
    PENDING("pending"),
    SWAPPING("swapping"),
    COMPLETED("completed"),
    REFUNDED("refunded"),
    FAILED("failed"),
    UNKNOWN("unknown")
}

@JsonIgnoreUnknownKeys
@Serializable
data class SwapkitErrorDto(
    @SerialName("error") val error: String? = null,
    @SerialName("message") val message: String? = null,
)
