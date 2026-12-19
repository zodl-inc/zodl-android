package co.electriccoin.zcash.ui.common.serialization

import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackStatus
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads a SwapKit `/track` `status` or `trackingStatus`. An absent, null or blank status decodes to null, a status
 * this app does not know to [SwapkitTrackStatus.UNKNOWN]; decoding never throws for any string, number or null.
 */
object SwapkitTrackStatusSerializer : KSerializer<SwapkitTrackStatus?> {
    override val descriptor = PrimitiveSerialDescriptor("SwapkitTrackStatus", PrimitiveKind.STRING)

    @OptIn(ExperimentalSerializationApi::class)
    override fun serialize(encoder: Encoder, value: SwapkitTrackStatus?) {
        if (value == null) encoder.encodeNull() else encoder.encodeString(value.apiValue)
    }

    override fun deserialize(decoder: Decoder): SwapkitTrackStatus? =
        decoder.decodeLenientApiValue()?.let { decoded ->
            SwapkitTrackStatus.entries.firstOrNull { it.apiValue.equals(decoded, ignoreCase = true) }
                ?: SwapkitTrackStatus.UNKNOWN
        }
}

/**
 * The trimmed text of a JSON string or number, or null for a JSON null, a blank string or any other JSON value,
 * so a value the API changes shape of never fails the whole response.
 */
internal fun Decoder.decodeLenientApiValue(): String? {
    val raw =
        if (this is JsonDecoder) {
            (decodeJsonElement() as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
        } else {
            decodeString()
        }
    return raw?.trim()?.takeIf { it.isNotEmpty() }
}
