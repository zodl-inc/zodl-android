package co.electriccoin.zcash.ui.common.serialization

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.math.BigDecimal
import kotlin.math.absoluteValue

/**
 * Reads a SwapKit number that may arrive as either a JSON string ("99.01") or a bare JSON number (35.1): SwapKit
 * mixes the two, amounts coming back as strings while `price`/`price_usd` come back as numbers. Like
 * [decodeLenientApiValue], decoding never throws: an absent, null, blank or non-numeric value decodes to null, so a
 * field the API changes shape of never fails the whole response. A number whose precision or scale exceeds
 * [MAX_LENIENT_DECIMAL_DIGITS] digits also decodes to null, so a value such as `1e1000000000` can never make a later
 * plain-string conversion allocate a billion digits. Serialization always emits a plain string.
 */
object LenientBigDecimalSerializer : KSerializer<BigDecimal?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("LenientBigDecimal", PrimitiveKind.STRING)

    @OptIn(ExperimentalSerializationApi::class)
    override fun serialize(
        encoder: Encoder,
        value: BigDecimal?
    ) {
        if (value == null) encoder.encodeNull() else encoder.encodeString(value.toPlainString())
    }

    override fun deserialize(decoder: Decoder): BigDecimal? =
        decoder
            .decodeLenientApiValue()
            ?.toBigDecimalOrNull()
            ?.takeIf { it.isWithinLenientBounds() }
}

private fun BigDecimal.isWithinLenientBounds(): Boolean =
    precision() <= MAX_LENIENT_DECIMAL_DIGITS && scale().absoluteValue <= MAX_LENIENT_DECIMAL_DIGITS

/** The most digits of precision, and of scale either way, a SwapKit number may have. */
internal const val MAX_LENIENT_DECIMAL_DIGITS = 40
