@file:OptIn(ExperimentalPostQuantumOhttp::class)

package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.lightwallet.client.ExperimentalPostQuantumOhttp
import co.electriccoin.lightwallet.client.model.OhttpConfiguration
import co.electriccoin.lightwallet.client.model.OhttpEnvelopeV2Ed25519Key
import co.electriccoin.lightwallet.client.model.OhttpEnvelopeV2SlhDsaKey
import co.electriccoin.lightwallet.client.model.OhttpPqFloor
import co.electriccoin.lightwallet.client.model.OhttpRelayWeightsMlDsaKey
import co.electriccoin.zcash.ui.common.provider.OhttpBuildConfiguration.NetworkValues
import co.electriccoin.zcash.ui.common.provider.OhttpBuildConfiguration.PostQuantumValues
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val FIRST_RELAY = "https://relay-independent.example/relay"
private const val SECOND_RELAY = "https://relay-independent-b.example/relay"
private const val STATE_DIRECTORY = "/data/user/0/app/no_backup/ohttp-envelope-v2"
private val RELAY_DIGESTS = setOf(FIRST_RELAY, SECOND_RELAY).map(LightWalletEndpointProvider::sha256Hex).toSet()
private val POST_QUANTUM =
    PostQuantumValues(
        signingPublicKeyV2Ed25519 = "ed25519:1:${"ab".repeat(32)}",
        signingPublicKeyPq = "slh-dsa-sha2-256s:1:${"cd".repeat(64)}",
        signingPublicKeyV2Ed25519Next = "ed25519:2:${"ef".repeat(32)}",
        signingPublicKeyPqNext = "slh-dsa-sha2-256s:2:${"12".repeat(64)}",
        minSigningGeneration = "1",
        pqFloor = "pq1",
        relayWeightsPublicKeyPq = "ml-dsa-87:1:${"34".repeat(2592)}",
    )

class OhttpBuildConfigurationTest {
    private val mainnet =
        NetworkValues(
            gatewayHost = "ohttp-gateway.example",
            relayUrl = "https://relay-mainnet.example/relay",
            keysDnsName = "mainnet.ohttp-keys.example",
            signingPublicKey = "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
        )
    private val testnet =
        NetworkValues(
            gatewayHost = "ohttp-gateway-testnet.example",
            relayUrl = "https://relay-testnet.example/relay",
            keysDnsName = "testnet.ohttp-keys.example",
            signingPublicKey = "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c",
        )
    private val none = NetworkValues("", "", "", "")

    @Test
    fun aBuildWithoutValuesHasOhttpOff() {
        assertNull(OhttpBuildConfiguration.of(mainnet = none, testnet = none))
    }

    @Test
    fun eachNetworkWithValuesIsConfiguredAndTheOtherOff() {
        val onlyMainnet = assertNotNull(OhttpBuildConfiguration.of(mainnet = mainnet, testnet = none))
        assertEquals(mainnet.gatewayHost, onlyMainnet.mainnet?.gatewayHost)
        assertNull(onlyMainnet.testnet)
        val both = assertNotNull(OhttpBuildConfiguration.of(mainnet = mainnet, testnet = testnet))
        assertEquals(testnet.relayUrl, both.testnet?.relayUrl)
    }

    @Test
    fun theRelayListAndTheWeightsKeyReachTheSdkConfiguration() {
        val listed =
            mainnet.copy(
                relayUrls = "${mainnet.relayUrl},https://relay-mainnet-b.example/relay",
                relayWeightsPublicKey = "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c",
            )
        val configured = assertNotNull(OhttpBuildConfiguration.of(mainnet = listed, testnet = none)).mainnet
        assertEquals(listed.relayUrls, configured?.relayUrl)
        assertEquals(listed.relayWeightsPublicKey, configured?.relayWeightsPublicKey)
    }

    @Test
    fun spacesAndEmptyEntriesAreDroppedFromTheRelayList() {
        val second = "https://relay-mainnet-b.example/relay"
        val listed = mainnet.copy(relayUrls = " ${mainnet.relayUrl} , $second,")
        val configured = assertNotNull(OhttpBuildConfiguration.of(mainnet = listed, testnet = none)).mainnet
        assertEquals("${mainnet.relayUrl},$second", configured?.relayUrl)
    }

    @Test
    fun withoutAListTheSingleRelayAndNoWeightsKeyStay() {
        val configured = assertNotNull(OhttpBuildConfiguration.of(mainnet = mainnet, testnet = none)).mainnet
        assertEquals(mainnet.relayUrl, configured?.relayUrl)
        assertEquals("", configured?.relayWeightsPublicKey)
    }

    @Test
    fun theListAndTheWeightsKeyAreNeverShown() {
        val values =
            mainnet.copy(
                relayUrls = "${mainnet.relayUrl},https://relay-mainnet-b.example/relay",
                relayWeightsPublicKey = "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c",
            )
        val shown = values.toString() + OhttpBuildConfiguration.of(values, none).toString()
        assertFalse(shown.contains(values.relayUrls), shown)
        assertFalse(shown.contains(values.relayWeightsPublicKey), shown)
    }

    @Test
    fun theValuesAreNeverShown() {
        val shown = mainnet.toString() + OhttpBuildConfiguration.of(mainnet, testnet).toString()
        listOf(mainnet, testnet).forEach { values ->
            listOf(values.gatewayHost, values.relayUrl, values.keysDnsName, values.signingPublicKey).forEach {
                assertFalse(shown.contains(it), shown)
            }
        }
    }

    @Test
    fun thePostQuantumPathIsOffByDefault() {
        assertFalse(mainnet.postQuantumEnabled)
        assertFalse(NetworkValues("", "", "", "", postQuantum = POST_QUANTUM).postQuantumEnabled)
        assertTrue(mainnet.postQuantum.isEmpty())
        assertNull(mainnet.copy(postQuantum = OhttpPostQuantumAppConfig.mainnet).postQuantumValues())
        assertNull(testnet.copy(postQuantum = OhttpPostQuantumAppConfig.testnet).postQuantumValues())
        assertNull(mainnet.copy(postQuantum = POST_QUANTUM).postQuantumValues())
    }

    /**
     * app-config carries the post-quantum values of a network or none of them: either way the build must not hold a
     * partial or malformed group.
     */
    @Test
    fun thePackageValuesAreEmptyOrWellFormed() {
        listOf(OhttpPostQuantumAppConfig.mainnet, OhttpPostQuantumAppConfig.testnet).forEach { values ->
            assertTrue(values.isEmpty() || values.refusal() == null, values.refusal() ?: "")
        }
    }

    /** app-config sets PQ_ENABLED_<NET> only for a network whose release carries its version 2 values. */
    @Test
    fun aSwitchOfThePackageIsOnOnlyWithValidValues() {
        listOf(
            OhttpPostQuantumAppConfig.MAINNET_ENABLED to OhttpPostQuantumAppConfig.mainnet,
            OhttpPostQuantumAppConfig.TESTNET_ENABLED to OhttpPostQuantumAppConfig.testnet,
        ).forEach { (enabled, values) ->
            if (enabled) {
                assertFalse(values.isEmpty())
                assertNull(values.refusal(), values.refusal() ?: "")
            }
        }
    }

    /** Post-quantum values alone never turn OHTTP on for a network, even with the switch on. */
    @Test
    fun withThePostQuantumPathOffItsValuesChangeNothing() {
        val withValues = mainnet.copy(postQuantum = POST_QUANTUM)
        val testnetWithValues = testnet.copy(postQuantum = POST_QUANTUM)
        assertNull(withValues.postQuantumValues())
        assertNull(withValues.copy(postQuantumEnabled = false).postQuantumValues())
        assertEquals(
            OhttpBuildConfiguration.of(mainnet, testnet),
            OhttpBuildConfiguration.of(withValues, testnetWithValues),
        )
        assertNull(
            OhttpBuildConfiguration.of(none.copy(postQuantum = POST_QUANTUM, postQuantumEnabled = true), none)
        )
    }

    /**
     * Testnet (switch off) keeps the classical configuration. Version 2 keys need the state directory, else the SDK
     * refuses the whole configuration.
     */
    @Test
    fun withThePostQuantumPathOnItsValuesGoToTheSdk() {
        val withValues = mainnet.copy(postQuantum = POST_QUANTUM, postQuantumEnabled = true)
        assertEquals(POST_QUANTUM, withValues.postQuantumValues())
        val configured = assertNotNull(OhttpBuildConfiguration.of(withValues, testnet, STATE_DIRECTORY))
        val network = assertNotNull(configured.mainnet)
        assertEquals(
            OhttpEnvelopeV2Ed25519Key.of(POST_QUANTUM.signingPublicKeyV2Ed25519),
            network.signingPublicKeyV2Ed25519
        )
        assertEquals(OhttpEnvelopeV2SlhDsaKey.of(POST_QUANTUM.signingPublicKeyPq), network.signingPublicKeyPq)
        assertEquals(
            OhttpEnvelopeV2Ed25519Key.of(POST_QUANTUM.signingPublicKeyV2Ed25519Next),
            network.signingPublicKeyV2Ed25519Next
        )
        assertEquals(OhttpEnvelopeV2SlhDsaKey.of(POST_QUANTUM.signingPublicKeyPqNext), network.signingPublicKeyPqNext)
        assertEquals(1L, network.minSigningGeneration)
        assertEquals(OhttpPqFloor.PQ1, network.pqFloor)
        assertEquals(
            OhttpRelayWeightsMlDsaKey.of(POST_QUANTUM.relayWeightsPublicKeyPq),
            network.relayWeightsPublicKeyPq
        )
        assertEquals(mainnet.gatewayHost, network.gatewayHost)
        assertEquals(OhttpBuildConfiguration.of(mainnet, testnet)?.testnet, configured.testnet)
        assertEquals(STATE_DIRECTORY, configured.envelopeV2StateDirectory)
    }

    @Test
    fun withoutPostQuantumValuesNoStateDirectoryIsPassed() {
        assertNull(OhttpBuildConfiguration.of(mainnet, testnet, STATE_DIRECTORY)?.envelopeV2StateDirectory)
        assertEquals(
            OhttpBuildConfiguration.of(mainnet, testnet),
            OhttpBuildConfiguration.of(mainnet, testnet, STATE_DIRECTORY)
        )
    }

    @Test
    fun withoutAStateDirectoryThePostQuantumPathStaysOff() {
        val withValues = mainnet.copy(postQuantum = POST_QUANTUM, postQuantumEnabled = true)
        listOf(null, "", " ").forEach { directory ->
            assertEquals(
                OhttpBuildConfiguration.of(mainnet, testnet),
                OhttpBuildConfiguration.of(withValues, testnet, directory),
            )
        }
    }

    @Test
    fun minimalPostQuantumValuesLeaveTheOptionalSdkParametersEmpty() {
        val minimal =
            PostQuantumValues(
                signingPublicKeyV2Ed25519 = POST_QUANTUM.signingPublicKeyV2Ed25519,
                signingPublicKeyPq = POST_QUANTUM.signingPublicKeyPq,
            )
        val switchedOn = mainnet.copy(postQuantum = minimal, postQuantumEnabled = true)
        val network = assertNotNull(OhttpBuildConfiguration.of(switchedOn, none, STATE_DIRECTORY)?.mainnet)
        assertNotNull(network.signingPublicKeyV2Ed25519)
        assertNull(network.signingPublicKeyV2Ed25519Next)
        assertNull(network.signingPublicKeyPqNext)
        assertNull(network.relayWeightsPublicKeyPq)
        assertEquals(0L, network.minSigningGeneration)
        assertEquals(OhttpPqFloor.NONE, network.pqFloor)
    }

    @Test
    fun withThePostQuantumPathOnButNoValuesItStaysOff() {
        assertNull(mainnet.copy(postQuantumEnabled = true).postQuantumValues())
        val blank = PostQuantumValues(pqFloor = " ")
        assertNull(mainnet.copy(postQuantum = blank, postQuantumEnabled = true).postQuantumValues())
    }

    @Test
    fun eachNetworkFollowsItsOwnSwitch() {
        val mainnetOn = mainnet.copy(postQuantum = POST_QUANTUM, postQuantumEnabled = true)
        val testnetOff = testnet.copy(postQuantum = POST_QUANTUM, postQuantumEnabled = false)
        assertEquals(POST_QUANTUM, mainnetOn.postQuantumValues())
        assertNull(testnetOff.postQuantumValues())
        assertNull(mainnetOn.copy(postQuantumEnabled = false).postQuantumValues())
        assertEquals(POST_QUANTUM, testnetOff.copy(postQuantumEnabled = true).postQuantumValues())
    }

    @Test
    fun thePostQuantumValuesAreNormalized() {
        val written =
            PostQuantumValues(
                signingPublicKeyV2Ed25519 = " ${POST_QUANTUM.signingPublicKeyV2Ed25519.uppercase()} ",
                signingPublicKeyPq = "\t${POST_QUANTUM.signingPublicKeyPq.uppercase()}",
                signingPublicKeyV2Ed25519Next = "${POST_QUANTUM.signingPublicKeyV2Ed25519Next.uppercase()}\n",
                signingPublicKeyPqNext = " ${POST_QUANTUM.signingPublicKeyPqNext}",
                minSigningGeneration = " 1 ",
                pqFloor = " PQ1",
                relayWeightsPublicKeyPq = "${POST_QUANTUM.relayWeightsPublicKeyPq.uppercase()} ",
            )
        assertEquals(POST_QUANTUM, written.normalized())
        assertEquals(POST_QUANTUM, mainnet.copy(postQuantum = written, postQuantumEnabled = true).postQuantumValues())
        assertTrue(PostQuantumValues(pqFloor = " ", minSigningGeneration = "").normalized().isEmpty())
    }

    @Test
    fun validPostQuantumValuesHaveNoRefusal() {
        assertNull(POST_QUANTUM.refusal())
        val minimal =
            PostQuantumValues(
                signingPublicKeyV2Ed25519 = POST_QUANTUM.signingPublicKeyV2Ed25519,
                signingPublicKeyPq = POST_QUANTUM.signingPublicKeyPq,
            )
        assertNull(minimal.refusal())
        assertNull(minimal.copy(pqFloor = "none", minSigningGeneration = "0").refusal())
        assertEquals(minimal, mainnet.copy(postQuantum = minimal, postQuantumEnabled = true).postQuantumValues())
    }

    @Test
    fun invalidPostQuantumValuesAreIgnoredAsAWhole() {
        val ed = POST_QUANTUM.signingPublicKeyV2Ed25519
        val pq = POST_QUANTUM.signingPublicKeyPq
        val refusals =
            listOf(
                POST_QUANTUM.copy(signingPublicKeyV2Ed25519 = "") to "signingPublicKeyV2Ed25519: missing",
                POST_QUANTUM.copy(signingPublicKeyPq = "") to "signingPublicKeyPq: missing",
                POST_QUANTUM.copy(signingPublicKeyV2Ed25519 = ed.dropLast(1)) to "signingPublicKeyV2Ed25519: not",
                POST_QUANTUM.copy(signingPublicKeyV2Ed25519 = "${ed}0") to "signingPublicKeyV2Ed25519: not",
                POST_QUANTUM.copy(signingPublicKeyV2Ed25519 = ed.replace("ab", "gh")) to
                    "signingPublicKeyV2Ed25519: not",
                POST_QUANTUM.copy(signingPublicKeyV2Ed25519 = ed.replace(":1:", "::")) to
                    "signingPublicKeyV2Ed25519: not",
                POST_QUANTUM.copy(signingPublicKeyV2Ed25519 = ed.replace(":1:", ":x:")) to
                    "signingPublicKeyV2Ed25519: not",
                POST_QUANTUM.copy(signingPublicKeyV2Ed25519 = pq) to "signingPublicKeyV2Ed25519: not",
                POST_QUANTUM.copy(signingPublicKeyPq = ed) to "signingPublicKeyPq: not",
                POST_QUANTUM.copy(signingPublicKeyPq = pq.dropLast(2)) to "signingPublicKeyPq: not",
                POST_QUANTUM.copy(signingPublicKeyPq = pq.replace(":1:", ":3:")) to
                    "signingPublicKeyPq: generation differs",
                POST_QUANTUM.copy(signingPublicKeyPqNext = "") to "signingPublicKeyPqNext: missing",
                POST_QUANTUM.copy(signingPublicKeyV2Ed25519Next = "") to "signingPublicKeyV2Ed25519Next: missing",
                POST_QUANTUM.copy(signingPublicKeyV2Ed25519Next = ed.dropLast(1)) to
                    "signingPublicKeyV2Ed25519Next: not",
                POST_QUANTUM.copy(signingPublicKeyPqNext = ed) to "signingPublicKeyPqNext: not",
                POST_QUANTUM.copy(signingPublicKeyPqNext = pq.replace(":1:", ":3:")) to
                    "signingPublicKeyPqNext: generation differs",
                POST_QUANTUM.copy(signingPublicKeyV2Ed25519Next = ed, signingPublicKeyPqNext = pq) to
                    "signingPublicKeyV2Ed25519Next: same generation",
                POST_QUANTUM.copy(minSigningGeneration = "-1") to "minSigningGeneration: not a decimal",
                POST_QUANTUM.copy(minSigningGeneration = "1.0") to "minSigningGeneration: not a decimal",
                POST_QUANTUM.copy(minSigningGeneration = "9223372036854775808") to
                    "minSigningGeneration: not a decimal",
                POST_QUANTUM.copy(pqFloor = "pq2") to "pqFloor: not none or pq1",
                POST_QUANTUM.copy(relayWeightsPublicKeyPq = "ml-dsa-87:1:abcd") to "relayWeightsPublicKeyPq: not",
                POST_QUANTUM.copy(relayWeightsPublicKeyPq = ed) to "relayWeightsPublicKeyPq: not",
            )
        refusals.forEach { (values, expected) ->
            val refusal = assertNotNull(values.refusal(), "accepted: $expected")
            assertTrue(refusal.startsWith(expected), refusal)
            listOf(ed, pq, POST_QUANTUM.relayWeightsPublicKeyPq).forEach { assertFalse(refusal.contains(it), refusal) }
            val switchedOn = mainnet.copy(postQuantum = values, postQuantumEnabled = true)
            assertNull(switchedOn.postQuantumValues(), expected)
            // The rest of the configuration stays as it is.
            assertEquals(
                OhttpBuildConfiguration.of(mainnet, none),
                OhttpBuildConfiguration.of(switchedOn, none, STATE_DIRECTORY),
            )
        }
    }

    @Test
    fun thePostQuantumValuesAreNeverShown() {
        val values = mainnet.copy(postQuantum = POST_QUANTUM, postQuantumEnabled = true)
        val shown =
            listOf(
                values,
                POST_QUANTUM,
                POST_QUANTUM.normalized(),
                OhttpBuildConfiguration.of(values, none, STATE_DIRECTORY)
            ).joinToString()
        listOf(
            POST_QUANTUM.signingPublicKeyV2Ed25519,
            POST_QUANTUM.signingPublicKeyPq,
            POST_QUANTUM.signingPublicKeyV2Ed25519Next,
            POST_QUANTUM.signingPublicKeyPqNext,
            POST_QUANTUM.relayWeightsPublicKeyPq,
            "pq1",
        ).forEach { assertFalse(shown.contains(it), shown) }
    }

    @Test
    fun theConfigurationIsPassedToTheSdk() {
        val installed = mutableListOf<OhttpConfiguration?>()
        OhttpBuildConfiguration.install(mainnet, testnet) { installed += it }
        assertEquals(listOf(OhttpBuildConfiguration.of(mainnet, testnet)), installed)
    }

    @Test
    fun aRefusedConfigurationLeavesOhttpOffInsteadOfFailingTheStart() {
        val installed = mutableListOf<OhttpConfiguration?>()
        OhttpBuildConfiguration.install(mainnet, testnet) {
            installed += it
            require(it == null) { "mainnet: OHTTP configuration: relay URL: invalid" }
        }
        assertEquals(2, installed.size)
        assertNull(installed.last())
    }

    @Test
    fun aNonValidationErrorLeavesOhttpOffWithoutCrashing() {
        val installed = mutableListOf<OhttpConfiguration?>()
        OhttpBuildConfiguration.install(mainnet, testnet) {
            installed += it
            if (it != null) error("OHTTP configuration already read")
        }
        assertEquals(1, installed.size)
        assertNotNull(installed.first())
    }

    @Test
    fun onlyTheListedRelaysCountAsIndependent() {
        val listed = "https://relay-independent.example/relay"
        val digests = setOf(LightWalletEndpointProvider.sha256Hex(listed))

        assertTrue(LightWalletEndpointProvider.isIndependentRelay(listed, digests))
        // A different value, even a trailing slash or another letter case, is reported as not private.
        assertFalse(LightWalletEndpointProvider.isIndependentRelay("$listed/", digests))
        assertFalse(LightWalletEndpointProvider.isIndependentRelay(listed.replaceFirst("https", "HTTPS"), digests))
        assertFalse(LightWalletEndpointProvider.isIndependentRelay("https://relay-simulator.example/relay", digests))
        // The example relays of the tests are not among the production ones.
        assertFalse(LightWalletEndpointProvider.isIndependentRelay(mainnet.relayUrl))
    }

    @Test
    fun theIndependentRelayListIsReadAsListed() {
        val (first, second) = RELAY_DIGESTS.toList()

        assertEquals(RELAY_DIGESTS, LightWalletEndpointProvider.parseRelayDigests("$first,$second"))
    }

    @Test
    fun aBlankOrMalformedListMakesNoRelayIndependent() {
        val (first, second) = RELAY_DIGESTS.toList()

        listOf(
            "",
            " ",
            "$first,",
            "$first,,$second",
            "$first, $second",
            first.uppercase(),
            first.dropLast(1),
            "$first,$SECOND_RELAY",
        ).forEach { value ->
            assertEquals(emptySet(), LightWalletEndpointProvider.parseRelayDigests(value), "accepted: $value")
        }
        assertFalse(
            LightWalletEndpointProvider.isIndependentRelay(
                FIRST_RELAY,
                LightWalletEndpointProvider.parseRelayDigests("")
            )
        )
    }

    @Test
    fun aListOfOnlyIndependentRelaysIsPrivate() {
        assertTrue(LightWalletEndpointProvider.areIndependentRelays(listOf(FIRST_RELAY, SECOND_RELAY), RELAY_DIGESTS))
    }

    @Test
    fun aRelaySimulatorInTheListMakesTheGatewayNotPrivate() {
        assertFalse(
            LightWalletEndpointProvider.areIndependentRelays(
                listOf(FIRST_RELAY, "https://relay-simulator.example/relay"),
                RELAY_DIGESTS
            )
        )
    }

    @Test
    fun anEmptyRelayListIsNotPrivate() {
        assertFalse(LightWalletEndpointProvider.areIndependentRelays(emptyList(), RELAY_DIGESTS))
    }
}
