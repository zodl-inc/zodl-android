package co.electriccoin.zcash.ui.common.serialization

import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackType
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Reads a SwapKit `/track` `type`. An absent, null or blank type decodes to null, a type this app does not know to
 * [SwapkitTrackType.UNKNOWN]; decoding never throws for any string, number or null.
 */
object SwapkitTrackTypeSerializer : KSerializer<SwapkitTrackType?> {
    override val descriptor = PrimitiveSerialDescriptor("SwapkitTrackType", PrimitiveKind.STRING)

    @OptIn(ExperimentalSerializationApi::class)
    override fun serialize(encoder: Encoder, value: SwapkitTrackType?) {
        if (value == null) encoder.encodeNull() else encoder.encodeString(value.apiValue)
    }

    override fun deserialize(decoder: Decoder): SwapkitTrackType? =
        decoder.decodeLenientApiValue()?.let { decoded ->
            SwapkitTrackType.entries.firstOrNull { it.apiValue.equals(decoded, ignoreCase = true) }
                ?: SwapkitTrackType.UNKNOWN
        }
}
