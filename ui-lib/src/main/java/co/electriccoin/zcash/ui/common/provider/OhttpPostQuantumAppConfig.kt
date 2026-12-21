package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.zcash.ui.common.provider.OhttpBuildConfiguration.PostQuantumValues
import com.zodl.appconfig.AppConfig

/**
 * Where the post-quantum OHTTP values of this build come from ([OhttpBuildConfiguration.PostQuantumValues]).
 *
 * Each network reads its constants of `AppConfig.Ohttp` (`app-config` 1.4.0 and later), `<NET>` being `MAINNET` or
 * `TESTNET`. An absent value is `""`, so a network whose release carries none has [PostQuantumValues.isEmpty]:
 *
 * - `signingPublicKeyV2Ed25519` = `SIGNING_PUBKEY_V2_ED25519_<NET>`
 * - `signingPublicKeyPq` = `SIGNING_PUBKEY_PQ_<NET>`
 * - `signingPublicKeyV2Ed25519Next` = `SIGNING_PUBKEY_V2_ED25519_NEXT_<NET>`
 * - `signingPublicKeyPqNext` = `SIGNING_PUBKEY_PQ_NEXT_<NET>`
 * - `minSigningGeneration` = `MIN_SIGNING_GENERATION_<NET>`
 * - `pqFloor` = `PQ_FLOOR_<NET>`
 * - `relayWeightsPublicKeyPq` = `RELAY_WEIGHTS_PUBKEY_PQ_<NET>`
 *
 * The values reach the SDK only with the switch of the network on, [MAINNET_ENABLED] / [TESTNET_ENABLED]
 * (`PQ_ENABLED_<NET>`, which `app-config` sets only when the release carries the network's version 2 values), and
 * only when they are valid ([OhttpBuildConfiguration.NetworkValues.postQuantumValues]).
 */
object OhttpPostQuantumAppConfig {
    const val MAINNET_ENABLED: Boolean = AppConfig.Ohttp.PQ_ENABLED_MAINNET

    const val TESTNET_ENABLED: Boolean = AppConfig.Ohttp.PQ_ENABLED_TESTNET

    val mainnet: PostQuantumValues =
        PostQuantumValues(
            signingPublicKeyV2Ed25519 = AppConfig.Ohttp.SIGNING_PUBKEY_V2_ED25519_MAINNET,
            signingPublicKeyPq = AppConfig.Ohttp.SIGNING_PUBKEY_PQ_MAINNET,
            signingPublicKeyV2Ed25519Next = AppConfig.Ohttp.SIGNING_PUBKEY_V2_ED25519_NEXT_MAINNET,
            signingPublicKeyPqNext = AppConfig.Ohttp.SIGNING_PUBKEY_PQ_NEXT_MAINNET,
            minSigningGeneration = AppConfig.Ohttp.MIN_SIGNING_GENERATION_MAINNET,
            pqFloor = AppConfig.Ohttp.PQ_FLOOR_MAINNET,
            relayWeightsPublicKeyPq = AppConfig.Ohttp.RELAY_WEIGHTS_PUBKEY_PQ_MAINNET,
        )

    val testnet: PostQuantumValues =
        PostQuantumValues(
            signingPublicKeyV2Ed25519 = AppConfig.Ohttp.SIGNING_PUBKEY_V2_ED25519_TESTNET,
            signingPublicKeyPq = AppConfig.Ohttp.SIGNING_PUBKEY_PQ_TESTNET,
            signingPublicKeyV2Ed25519Next = AppConfig.Ohttp.SIGNING_PUBKEY_V2_ED25519_NEXT_TESTNET,
            signingPublicKeyPqNext = AppConfig.Ohttp.SIGNING_PUBKEY_PQ_NEXT_TESTNET,
            minSigningGeneration = AppConfig.Ohttp.MIN_SIGNING_GENERATION_TESTNET,
            pqFloor = AppConfig.Ohttp.PQ_FLOOR_TESTNET,
            relayWeightsPublicKeyPq = AppConfig.Ohttp.RELAY_WEIGHTS_PUBKEY_PQ_TESTNET,
        )
}
