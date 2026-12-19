@file:OptIn(ExperimentalSerializationApi::class)

package co.electriccoin.zcash.ui.common.model.metadata

import androidx.compose.ui.graphics.Color
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.serialization.BigDecimalSerializer
import co.electriccoin.zcash.ui.common.serialization.ColorSerializer
import co.electriccoin.zcash.ui.common.serialization.InstantSerializer
import co.electriccoin.zcash.ui.common.serialization.METADATA_SERIALIZATION_V3
import co.electriccoin.zcash.ui.common.serialization.SwapStatusSerializer
import co.electriccoin.zcash.ui.common.serialization.ZatoshiSerializer
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonIgnoreUnknownKeys
import java.math.BigDecimal
import java.time.Instant

@JsonIgnoreUnknownKeys
@Serializable
data class MetadataV3(
    @SerialName("version")
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val version: Int = METADATA_SERIALIZATION_V3,
    @SerialName("lastUpdated")
    @Serializable(InstantSerializer::class)
    val lastUpdated: Instant,
    @SerialName("accountMetadata")
    val accountMetadata: AccountMetadataV3
)

@JsonIgnoreUnknownKeys
@Serializable
data class AccountMetadataV3(
    @SerialName("bookmarked")
    val bookmarked: List<BookmarkMetadataV3>,
    @SerialName("read")
    val read: List<String>,
    @SerialName("annotations")
    val annotations: List<AnnotationMetadataV3>,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    @SerialName("swaps")
    val swaps: SwapsMetadataV3 = SwapsMetadataV3(swapIds = emptyList(), lastUsedAssetHistory = emptySet()),
    @SerialName("appearance")
    val appearance: AccountAppearanceMetadataV3? = null,
)

/**
 * How the account looks: [color] is its icon colour, stored as `#RRGGBB` in sRGB. A legacy
 * `#RRGGBBAA` value is still read, with its alpha ignored.
 */
@JsonIgnoreUnknownKeys
@Serializable
data class AccountAppearanceMetadataV3(
    @SerialName("color")
    @Serializable(ColorSerializer::class)
    val color: Color,
    @SerialName("lastUpdated")
    @Serializable(InstantSerializer::class)
    val lastUpdated: Instant,
)

@JsonIgnoreUnknownKeys
@Serializable
data class BookmarkMetadataV3(
    @SerialName("txId")
    val txId: String,
    @SerialName("lastUpdated")
    @Serializable(InstantSerializer::class)
    val lastUpdated: Instant,
    @SerialName("isBookmarked")
    val isBookmarked: Boolean
)

@JsonIgnoreUnknownKeys
@Serializable
data class AnnotationMetadataV3(
    @SerialName("txId")
    val txId: String,
    @SerialName("content")
    val content: String?,
    @SerialName("lastUpdated")
    @Serializable(InstantSerializer::class)
    val lastUpdated: Instant,
)

@JsonIgnoreUnknownKeys
@Serializable
data class SwapsMetadataV3(
    @SerialName("swapIds")
    val swapIds: List<SwapMetadataV3>,
    @SerialName("lastUsedAssetHistory")
    val lastUsedAssetHistory: Set<String>
)

@JsonIgnoreUnknownKeys
@Serializable
data class SwapMetadataV3(
    @SerialName("depositAddress")
    val depositAddress: String,
    @SerialName("provider")
    val provider: String,
    @SerialName("totalFees")
    @Serializable(ZatoshiSerializer::class)
    val totalFees: Zatoshi,
    @SerialName("totalFeesUsd")
    @Serializable(BigDecimalSerializer::class)
    val totalFeesUsdInternal: BigDecimal? = null,
    @SerialName("totalUSDFees")
    @Serializable(BigDecimalSerializer::class)
    val totalUSDFeesInternal: BigDecimal? = null,
    @SerialName("lastUpdated")
    @Serializable(InstantSerializer::class)
    val lastUpdated: Instant,
    @SerialName("fromAsset")
    @Serializable(MetadataSimpleSwapAssetV3Serializer::class)
    val fromAsset: MetadataSimpleSwapAssetV3,
    @SerialName("toAsset")
    @Serializable(MetadataSimpleSwapAssetV3Serializer::class)
    val toAsset: MetadataSimpleSwapAssetV3,
    @SerialName("exactInput")
    val exactInput: Boolean?,
    @Serializable(SwapStatusSerializer::class)
    @SerialName("status")
    val status: SwapStatus?,
    @Serializable(BigDecimalSerializer::class)
    @SerialName("amountOutFormatted")
    val amountOutFormatted: BigDecimal?,
    /** The id of the deposit transaction, in display byte order. Absent on records written before it existed. */
    @SerialName("depositTxId")
    val depositTxId: String? = null,
    /** The chain id the provider tracks the deposit transaction on. */
    @SerialName("chainId")
    val chainId: String? = null,
    /** The provider's id of the swap. */
    @SerialName("swapId")
    val swapId: String? = null,
    /** The slippage tolerance the swap was quoted with, in percent. */
    @SerialName("slippage")
    @Serializable(BigDecimalSerializer::class)
    val slippage: BigDecimal? = null,
    /** The time after which the provider no longer honours the deposit. */
    @SerialName("deadline")
    @Serializable(InstantSerializer::class)
    val deadline: Instant? = null,
    /** The affiliate fee of the swap, in units of the origin asset. */
    @SerialName("affiliateFee")
    @Serializable(BigDecimalSerializer::class)
    val affiliateFee: BigDecimal? = null,
    /** The amount sent, in units of the origin asset. */
    @SerialName("amountInFormatted")
    @Serializable(BigDecimalSerializer::class)
    val amountInFormatted: BigDecimal? = null,
    /** The address the user receives the swapped asset at. */
    @SerialName("destinationAddress")
    val destinationAddress: String? = null,
    /** The wallet's address a refund is paid to, the one the swap memo names. */
    @SerialName("refundAddress")
    val refundAddress: String? = null,
    /** The USD value of the amount sent, at the quote's prices. */
    @SerialName("amountInUsd")
    @Serializable(BigDecimalSerializer::class)
    val amountInUsd: BigDecimal? = null,
    /** The USD value of the quoted amount received, at the quote's prices. */
    @SerialName("amountOutUsd")
    @Serializable(BigDecimalSerializer::class)
    val amountOutUsd: BigDecimal? = null,
    /** The provider's identifier of the asset sold, which tells apart two assets of one ticker on one chain. */
    @SerialName("fromAssetId")
    val fromAssetId: String? = null,
    /** The provider's identifier of the asset bought, which tells apart two assets of one ticker on one chain. */
    @SerialName("toAssetId")
    val toAssetId: String? = null,
    /**
     * The amount the quote expected to receive. [amountOutFormatted] becomes the amount actually received once the
     * provider reports it, and [amountOutUsd] stays the quoted amount's value, so this is what scales it.
     */
    @SerialName("quotedAmountOutFormatted")
    @Serializable(BigDecimalSerializer::class)
    val quotedAmountOutFormatted: BigDecimal? = null,
    /**
     * The amount refunded, in units of the origin asset, saved when the provider reports the swap refunded, so the
     * refund keeps its amount when a later answer no longer reports it.
     */
    @SerialName("refundedAmountFormatted")
    @Serializable(BigDecimalSerializer::class)
    val refundedAmountFormatted: BigDecimal? = null,
) {
    @Transient
    val totalFeesUsd: BigDecimal = checkNotNull(totalFeesUsdInternal ?: totalUSDFeesInternal)

    /** The identity of this swap record; see [swapMetadataKey]. */
    val swapKey: String
        get() = swapMetadataKey(provider = provider, depositAddress = depositAddress, depositTxId = depositTxId)
}

/**
 * The identity of a swap record. A provider whose deposit address is shared by every swap
 * ([SwapProvider.isDepositAddressShared]) is keyed by the deposit transaction id; every other provider keeps the
 * per-swap deposit address it always used.
 */
fun swapMetadataKey(
    provider: String,
    depositAddress: String,
    depositTxId: String?
): String =
    if (SwapProvider.from(provider).isDepositAddressShared) depositTxId ?: depositAddress else depositAddress

data class MetadataSimpleSwapAssetV3(
    val token: String,
    val chain: String
)
