@file:OptIn(ExperimentalPostQuantumOhttp::class)

package co.electriccoin.zcash.ui.common.provider

import cash.z.ecc.android.sdk.Ohttp
import co.electriccoin.lightwallet.client.ExperimentalPostQuantumOhttp
import co.electriccoin.lightwallet.client.model.OhttpConfiguration
import co.electriccoin.lightwallet.client.model.OhttpEnvelopeV2Ed25519Key
import co.electriccoin.lightwallet.client.model.OhttpEnvelopeV2SlhDsaKey
import co.electriccoin.lightwallet.client.model.OhttpNetworkConfiguration
import co.electriccoin.lightwallet.client.model.OhttpPqFloor
import co.electriccoin.lightwallet.client.model.OhttpRelayWeightsMlDsaKey
import co.electriccoin.zcash.spackle.Twig
import java.util.Locale

/**
 * The OHTTP configuration of this build, which the app passes to the SDK once at startup.
 *
 * The SDK carries no OHTTP endpoint or key. The app takes them from the `app-config` dependency
 * (`AppConfig.Ohttp`), which that repository's CI generates from secrets. An empty network (all values empty)
 * has OHTTP off: it offers only the Public connection, and CMC, NEAR, Flexa and the OHTTP voting route, which need
 * the gateway, are unavailable or go the Public way. The values are never logged.
 */
object OhttpBuildConfiguration {
    /**
     * The values of one network as the build has them; all empty = OHTTP off for it.
     *
     * @param relayUrl the stable relay (`RELAY_URL_*`)
     * @param relayUrls the relays of the network, `,`-separated, in the order of the signed relay weights list and
     * starting with [relayUrl] (`RELAY_URLS_*`). Empty: the network has the single [relayUrl].
     * @param relayWeightsPublicKey the key that signs the relay weights block (`RELAY_WEIGHTS_PUBKEY_*`). Empty: the
     * shares of the relays stay equal.
     * @param postQuantum the post-quantum values of the network ([PostQuantumValues]); all empty by default. They
     * reach the SDK only with [postQuantumEnabled] on, and never decide on their own whether the network has OHTTP.
     * @param postQuantumEnabled the switch of the post-quantum path of the network (the version 2 signed key
     * configuration, the post-quantum floor and the post-quantum relay weights key), from `app-config`
     * (`PQ_ENABLED_*`); off by default. Off: no post-quantum value reaches the SDK, whatever the build carries, and
     * the SDK configuration is the one of a build without them. A build value, not a user setting.
     */
    data class NetworkValues(
        val gatewayHost: String,
        val relayUrl: String,
        val keysDnsName: String,
        val signingPublicKey: String,
        val relayUrls: String = "",
        val relayWeightsPublicKey: String = "",
        val postQuantum: PostQuantumValues = PostQuantumValues(),
        val postQuantumEnabled: Boolean = false,
    ) {
        override fun toString() = "NetworkValues(<redacted>)"

        /**
         * [relayUrls] without spaces around the entries and without empty entries (a trailing `,`), so a list
         * edited by hand does not make the SDK refuse the whole configuration and leave OHTTP off.
         */
        private fun normalizedRelayUrls(): String =
            relayUrls
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(",")

        /**
         * The post-quantum values that go to the SDK: [postQuantum] normalized, or null when [postQuantumEnabled] is
         * off, or when it is on and the network has none or they are not valid ([PostQuantumValues.refusal]).
         * Validation is all or nothing: one invalid value drops the whole group, with one warning naming the field and
         * the rule, never a value; the path then stays off for the network.
         */
        internal fun postQuantumValues(): PostQuantumValues? =
            if (!postQuantumEnabled) {
                null
            } else {
                val values = postQuantum.normalized()
                val refusal = if (values.isEmpty()) NO_POST_QUANTUM_VALUES else values.refusal()
                if (refusal != null) {
                    Twig.warn { "OHTTP post-quantum path off: $refusal" }
                }
                values.takeIf { refusal == null }
            }

        internal fun toConfiguration(): OhttpNetworkConfiguration? =
            if (
                listOf(gatewayHost, relayUrl, keysDnsName, signingPublicKey, relayUrls, relayWeightsPublicKey)
                    .all { it.isBlank() }
            ) {
                null
            } else {
                val configuration =
                    OhttpNetworkConfiguration(
                        gatewayHost = gatewayHost,
                        relayUrl = normalizedRelayUrls().ifBlank { relayUrl },
                        keysDnsName = keysDnsName,
                        signingPublicKey = signingPublicKey,
                        relayWeightsPublicKey = relayWeightsPublicKey,
                    )
                postQuantumValues()?.let { withPostQuantum(configuration, it) } ?: configuration
            }
    }

    /**
     * The post-quantum OHTTP values of one network, all optional: an empty value is an absent one.
     *
     * @param signingPublicKeyV2Ed25519 the Ed25519 key of the version 2 signed key configuration,
     * `ed25519:<generation>:<64 hex>`
     * @param signingPublicKeyPq the SLH-DSA-SHA2-256s key of the version 2 signed key configuration,
     * `slh-dsa-sha2-256s:<generation>:<128 hex>`
     * @param signingPublicKeyV2Ed25519Next the Ed25519 key of the successor pair, same format
     * @param signingPublicKeyPqNext the SLH-DSA-SHA2-256s key of the successor pair, same format
     * @param minSigningGeneration the lowest signing generation still accepted, decimal; empty = 0
     * @param pqFloor the post-quantum floor, `none` or `pq1`; empty = `none`
     * @param relayWeightsPublicKeyPq the ML-DSA-87 key of the relay weights block, `ml-dsa-87:<generation>:<5184 hex>`
     */
    data class PostQuantumValues(
        val signingPublicKeyV2Ed25519: String = "",
        val signingPublicKeyPq: String = "",
        val signingPublicKeyV2Ed25519Next: String = "",
        val signingPublicKeyPqNext: String = "",
        val minSigningGeneration: String = "",
        val pqFloor: String = "",
        val relayWeightsPublicKeyPq: String = "",
    ) {
        override fun toString() = "PostQuantumValues(<redacted>)"

        internal fun isEmpty() =
            listOf(
                signingPublicKeyV2Ed25519,
                signingPublicKeyPq,
                signingPublicKeyV2Ed25519Next,
                signingPublicKeyPqNext,
                minSigningGeneration,
                pqFloor,
                relayWeightsPublicKeyPq,
            ).all { it.isBlank() }

        /**
         * Without spaces around the values, and the keys and the floor in lower case: their `<algorithm>:` prefix
         * and the floor names are lower case already, the generation is decimal and the rest is hex.
         */
        internal fun normalized() =
            PostQuantumValues(
                signingPublicKeyV2Ed25519 = signingPublicKeyV2Ed25519.lowerCaseTrimmed(),
                signingPublicKeyPq = signingPublicKeyPq.lowerCaseTrimmed(),
                signingPublicKeyV2Ed25519Next = signingPublicKeyV2Ed25519Next.lowerCaseTrimmed(),
                signingPublicKeyPqNext = signingPublicKeyPqNext.lowerCaseTrimmed(),
                minSigningGeneration = minSigningGeneration.trim(),
                pqFloor = pqFloor.lowerCaseTrimmed(),
                relayWeightsPublicKeyPq = relayWeightsPublicKeyPq.lowerCaseTrimmed(),
            )

        private fun String.lowerCaseTrimmed() = trim().lowercase(Locale.ROOT)

        /**
         * Why these (normalized) values cannot be used, as `<field>: <rule>` without any value, or null when they are
         * valid:
         * - [signingPublicKeyV2Ed25519] and [signingPublicKeyPq] are required, each `<algorithm>:<generation>:<hex>`
         * with the exact hex length of its algorithm, and of the same generation;
         * - the successor pair is both or neither, each value of the same format, of one generation that differs
         * from the current one;
         * - [minSigningGeneration] is empty or decimal, [pqFloor] empty, `none` or `pq1`;
         * - [relayWeightsPublicKeyPq] is empty or `ml-dsa-87:<generation>:<5184 hex>`.
         */
        internal fun refusal(): String? = currentPairRefusal() ?: successorPairRefusal() ?: otherRefusal()

        private fun currentPairRefusal(): String? {
            val generation = KeyFormat.ED25519.generationOf(signingPublicKeyV2Ed25519)
            val generationPq = KeyFormat.SLH_DSA.generationOf(signingPublicKeyPq)
            return when {
                signingPublicKeyV2Ed25519.isEmpty() -> "signingPublicKeyV2Ed25519: missing"
                generation == null -> "signingPublicKeyV2Ed25519: ${KeyFormat.ED25519.rule}"
                signingPublicKeyPq.isEmpty() -> "signingPublicKeyPq: missing"
                generationPq == null -> "signingPublicKeyPq: ${KeyFormat.SLH_DSA.rule}"
                generationPq != generation -> "signingPublicKeyPq: $GENERATION_DIFFERS"
                else -> null
            }
        }

        private fun successorPairRefusal(): String? {
            val current = KeyFormat.ED25519.generationOf(signingPublicKeyV2Ed25519)
            val generation = KeyFormat.ED25519.generationOf(signingPublicKeyV2Ed25519Next)
            val generationPq = KeyFormat.SLH_DSA.generationOf(signingPublicKeyPqNext)
            return when {
                signingPublicKeyV2Ed25519Next.isEmpty() && signingPublicKeyPqNext.isEmpty() -> null
                signingPublicKeyV2Ed25519Next.isEmpty() -> "signingPublicKeyV2Ed25519Next: missing, $BOTH_OR_NEITHER"
                signingPublicKeyPqNext.isEmpty() -> "signingPublicKeyPqNext: missing, $BOTH_OR_NEITHER"
                generation == null -> "signingPublicKeyV2Ed25519Next: ${KeyFormat.ED25519.rule}"
                generationPq == null -> "signingPublicKeyPqNext: ${KeyFormat.SLH_DSA.rule}"
                generationPq != generation -> "signingPublicKeyPqNext: $GENERATION_DIFFERS"
                generation == current -> "signingPublicKeyV2Ed25519Next: same generation as the current pair"
                else -> null
            }
        }

        /** The SDK takes the minimum as a Long: a larger decimal is refused rather than lowered. */
        private fun otherRefusal(): String? {
            val minimumValid =
                minSigningGeneration.isEmpty() ||
                    decimalOf(minSigningGeneration)?.let { it <= Long.MAX_VALUE.toULong() } == true
            val weightsKeyValid =
                relayWeightsPublicKeyPq.isEmpty() || KeyFormat.ML_DSA.generationOf(relayWeightsPublicKeyPq) != null
            return when {
                !minimumValid -> "minSigningGeneration: not a decimal number"
                pqFloor !in PQ_FLOORS -> "pqFloor: not none or pq1"
                !weightsKeyValid -> "relayWeightsPublicKeyPq: ${KeyFormat.ML_DSA.rule}"
                else -> null
            }
        }
    }

    /** The format `<prefix>:<decimal generation>:<hex of hexLength lower-case digits>` of a post-quantum value key. */
    private enum class KeyFormat(
        val prefix: String,
        val hexLength: Int,
    ) {
        ED25519("ed25519", ED25519_HEX_LENGTH),
        SLH_DSA("slh-dsa-sha2-256s", SLH_DSA_HEX_LENGTH),
        ML_DSA("ml-dsa-87", ML_DSA_HEX_LENGTH);

        val rule: String
            get() = "not $prefix:<generation>:<$hexLength hex>"

        /** The generation of [value], or null when [value] does not have this format. */
        fun generationOf(value: String): ULong? {
            val parts = value.split(":")
            return parts
                .takeIf { it.size == KEY_PARTS && it[0] == prefix }
                ?.takeIf { (_, _, hex) -> hex.length == hexLength && hex.all { it in '0'..'9' || it in 'a'..'f' } }
                ?.let { (_, generation) -> decimalOf(generation) }
        }
    }

    /**
     * Called when the app goes to the background (process lifecycle `ON_STOP`).
     *
     * A no-op today: the SDK does not expose its OHTTP sender-context pool yet. With the SDK release that does, this
     * calls `Ohttp.clearSenderPool()` (which empties the SDK's pool, stops its refills, and clears the engine's pool
     * too once the SDK carries it), so no sender context outlives the foreground session; the foreground side then
     * calls `Ohttp.warmSenderPool()`.
     */
    fun onEnterBackground() = Unit

    /**
     * Hands the post-quantum [values] of a network (already validated) to its SDK [configuration]: the fields of
     * [values] as the SDK parameters of the same names, `signingPublicKeyV2Ed25519`, `signingPublicKeyPq`,
     * `signingPublicKeyV2Ed25519Next`, `signingPublicKeyPqNext`, `minSigningGeneration` (decimal, empty = 0),
     * `pqFloor` (empty = none) and `relayWeightsPublicKeyPq`; an empty key is absent.
     */
    internal fun withPostQuantum(
        configuration: OhttpNetworkConfiguration,
        values: PostQuantumValues,
    ): OhttpNetworkConfiguration =
        OhttpNetworkConfiguration(
            gatewayHost = configuration.gatewayHost,
            relayUrl = configuration.relayUrl,
            keysDnsName = configuration.keysDnsName,
            signingPublicKey = configuration.signingPublicKey,
            relayWeightsPublicKey = configuration.relayWeightsPublicKey,
            signingPublicKeyV2Ed25519 = values.signingPublicKeyV2Ed25519.orNull()?.let(OhttpEnvelopeV2Ed25519Key::of),
            signingPublicKeyPq = values.signingPublicKeyPq.orNull()?.let(OhttpEnvelopeV2SlhDsaKey::of),
            signingPublicKeyV2Ed25519Next =
                values.signingPublicKeyV2Ed25519Next.orNull()?.let(OhttpEnvelopeV2Ed25519Key::of),
            signingPublicKeyPqNext = values.signingPublicKeyPqNext.orNull()?.let(OhttpEnvelopeV2SlhDsaKey::of),
            minSigningGeneration = values.minSigningGeneration.orNull()?.toLong() ?: 0L,
            pqFloor = OhttpPqFloor.of(values.pqFloor),
            relayWeightsPublicKeyPq = values.relayWeightsPublicKeyPq.orNull()?.let(OhttpRelayWeightsMlDsaKey::of),
        )

    private fun String.orNull() = ifEmpty { null }

    /** Whether [configuration] carries the version 2 envelope keys (the post-quantum values reached it). */
    private fun hasPostQuantum(configuration: OhttpNetworkConfiguration?) =
        configuration?.signingPublicKeyV2Ed25519 != null

    /**
     * The SDK configuration of [mainnet] and [testnet], or null when the build has neither. Each network's
     * post-quantum path follows its own [NetworkValues.postQuantumEnabled].
     *
     * [envelopeV2StateDirectory] is the app-private directory of the version 2 envelope state. It goes to the SDK
     * exactly when a network carries post-quantum values: the SDK refuses the whole configuration when a network has
     * version 2 keys and no directory. Null or blank: no network gets post-quantum values (one warning when a switch
     * is on), so OHTTP itself stays configured.
     */
    fun of(
        mainnet: NetworkValues,
        testnet: NetworkValues,
        envelopeV2StateDirectory: String? = null,
    ): OhttpConfiguration? {
        val withoutDirectory = envelopeV2StateDirectory.isNullOrBlank()
        if (withoutDirectory && (mainnet.postQuantumEnabled || testnet.postQuantumEnabled)) {
            Twig.warn { "OHTTP post-quantum path off: no envelope state directory" }
        }
        val main = (if (withoutDirectory) mainnet.copy(postQuantumEnabled = false) else mainnet).toConfiguration()
        val test = (if (withoutDirectory) testnet.copy(postQuantumEnabled = false) else testnet).toConfiguration()
        return when {
            main == null && test == null -> null
            hasPostQuantum(main) || hasPostQuantum(test) -> OhttpConfiguration(main, test, envelopeV2StateDirectory)
            else -> OhttpConfiguration(mainnet = main, testnet = test)
        }
    }

    /**
     * Installs the configuration of [mainnet] and [testnet] in the SDK ([Ohttp.configure]).
     *
     * When the native library is already loaded, [configure] installs natively right away and throws
     * [IllegalArgumentException] on a refused value. Otherwise it installs in Kotlin and natively when the library
     * loads; a refusal at load turns OHTTP off and is logged inside the SDK. The SDK also throws
     * [IllegalStateException] when it read the OHTTP state before the first configure, or when a different
     * configuration is already installed.
     *
     * A refused configuration is logged by field and rule only (the SDK's message carries no value), and OHTTP
     * stays off: the app then behaves as a build without OHTTP instead of failing to start. An [IllegalStateException]
     * is logged and OHTTP stays as it is, so [android.app.Application.onCreate] completes instead of silently
     * crashing the process into a half state.
     *
     * @param envelopeV2StateDirectory the app-private directory of the version 2 envelope state ([of])
     * @param configure the SDK call, replaced in tests
     */
    fun install(
        mainnet: NetworkValues,
        testnet: NetworkValues,
        envelopeV2StateDirectory: String? = null,
        configure: (OhttpConfiguration?) -> Unit = Ohttp::configure,
    ) {
        val installed =
            try {
                of(mainnet, testnet, envelopeV2StateDirectory).also(configure)
            } catch (e: IllegalArgumentException) {
                Twig.error { "OHTTP configuration of this build refused, OHTTP stays off: ${e.message}" }
                configure(null)
                null
            } catch (e: IllegalStateException) {
                Twig.error(e) { "OHTTP configuration conflict or read before configure, OHTTP stays as it is" }
                null
            }
        Twig.info { "OHTTP: mainnet ${onOff(installed?.mainnet)}, testnet ${onOff(installed?.testnet)}" }
    }

    private fun onOff(network: OhttpNetworkConfiguration?) = if (network == null) "off" else "configured"
}

private const val ED25519_HEX_LENGTH = 64
private const val SLH_DSA_HEX_LENGTH = 128
private const val ML_DSA_HEX_LENGTH = 5184
private const val KEY_PARTS = 3
private const val BOTH_OR_NEITHER = "the successor pair is both or neither"
private const val GENERATION_DIFFERS = "generation differs from the Ed25519 key of its pair"
private const val NO_POST_QUANTUM_VALUES = "switched on, but the build has no post-quantum values for the network"
private val PQ_FLOORS = setOf("", "none", "pq1")

/** [value] as a decimal number: ASCII digits only, at most 64 bits; null otherwise. */
private fun decimalOf(value: String): ULong? =
    value.takeIf { it.isNotEmpty() && it.all { digit -> digit in '0'..'9' } }?.toULongOrNull()
