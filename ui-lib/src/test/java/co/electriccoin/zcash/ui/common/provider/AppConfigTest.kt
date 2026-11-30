package co.electriccoin.zcash.ui.common.provider

import com.zodl.appconfig.AppConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private const val DNS_LABEL = "[a-z0-9]([a-z0-9-]*[a-z0-9])?"
private val DNS_NAME = Regex("^$DNS_LABEL(\\.$DNS_LABEL)+$")
private val HTTPS_URL = Regex("^https://[^/\\s]+(/\\S*)?$")

/**
 * A relay URL in the form the SDK returns it from `relaysFor`: lower-case host, no port, no trailing slash. The app
 * compares the digests of those returned URLs, so a relay published in another form would never be shown as private.
 */
private val CANONICAL_RELAY_URL = Regex("^https://$DNS_LABEL(\\.$DNS_LABEL)+(/\\S*[^/\\s])?$")
private val HEX_64 = Regex("^[0-9a-f]{64}$")
private val HEX_64_ANY_CASE = Regex("^[0-9a-fA-F]{64}$")
private const val MAX_RELAYS = 8
private const val MAX_INDEPENDENT_RELAYS = 32

/** SHA-256 of the NEAR fee recipient the app had as a literal before it came from app-config. */
private const val FEE_RECIPIENT_SHA256 = "d7d29b467795af8fb050810aeaf163ee88dd52c1deafdd02228a7930ae10921b"

/**
 * Checks the values of the `app-config` dependency on every build. It replaces the former release-only
 * CI script that checked the OHTTP secrets: the values now ship in a published artifact, so the check runs where
 * the artifact is consumed. A failure names the field and the rule, never the value.
 */
class AppConfigTest {
    private class Network(
        val name: String,
        val gatewayHost: String,
        val relayUrl: String,
        val keysDnsName: String,
        val signingPublicKey: String,
        val relayUrls: String,
        val relayWeightsPublicKey: String,
    )

    private val mainnet =
        Network(
            name = "mainnet",
            gatewayHost = AppConfig.Ohttp.GATEWAY_HOST_MAINNET,
            relayUrl = AppConfig.Ohttp.RELAY_URL_MAINNET,
            keysDnsName = AppConfig.Ohttp.KEYS_DNS_NAME_MAINNET,
            signingPublicKey = AppConfig.Ohttp.SIGNING_PUBKEY_MAINNET,
            relayUrls = AppConfig.Ohttp.RELAY_URLS_MAINNET,
            relayWeightsPublicKey = AppConfig.Ohttp.RELAY_WEIGHTS_PUBKEY_MAINNET,
        )

    private val testnet =
        Network(
            name = "testnet",
            gatewayHost = AppConfig.Ohttp.GATEWAY_HOST_TESTNET,
            relayUrl = AppConfig.Ohttp.RELAY_URL_TESTNET,
            keysDnsName = AppConfig.Ohttp.KEYS_DNS_NAME_TESTNET,
            signingPublicKey = AppConfig.Ohttp.SIGNING_PUBKEY_TESTNET,
            relayUrls = AppConfig.Ohttp.RELAY_URLS_TESTNET,
            relayWeightsPublicKey = AppConfig.Ohttp.RELAY_WEIGHTS_PUBKEY_TESTNET,
        )

    private fun Network.values() =
        listOf(gatewayHost, relayUrl, keysDnsName, signingPublicKey, relayUrls, relayWeightsPublicKey)

    @Test
    fun all_twelve_values_are_set() {
        listOf(mainnet, testnet).forEach { n ->
            n.values().forEachIndexed { index, value ->
                assertTrue(value.isNotEmpty(), "${n.name} value #$index is empty")
            }
        }
    }

    @Test
    fun values_have_the_expected_format() {
        listOf(mainnet, testnet).forEach { n ->
            assertTrue(DNS_NAME.matches(n.gatewayHost), "${n.name} gateway host is not a lowercase DNS name")
            assertTrue(DNS_NAME.matches(n.keysDnsName), "${n.name} keys DNS name is not a lowercase DNS name")
            assertTrue(HTTPS_URL.matches(n.relayUrl), "${n.name} relay URL is not an https URL with a host")
            assertTrue(HEX_64.matches(n.signingPublicKey), "${n.name} signing key is not 64 lowercase hex characters")
        }
    }

    @Test
    fun relay_list_starts_with_the_stable_relay_and_has_no_duplicates() {
        listOf(mainnet, testnet).forEach { n ->
            val relays = n.relayUrls.split(",")
            assertTrue(relays.size in 1..MAX_RELAYS, "${n.name} relay list has ${relays.size} entries")
            assertEquals(n.relayUrl, relays.first(), "${n.name} relay list does not start with the stable relay")
            assertEquals(relays.size, relays.toSet().size, "${n.name} relay list names a relay twice")
            relays.forEach { assertTrue(HTTPS_URL.matches(it), "${n.name} relay list entry is not an https URL") }
        }
    }

    @Test
    fun weights_key_is_a_key_of_its_own() {
        listOf(mainnet, testnet).forEach { n ->
            assertTrue(
                HEX_64_ANY_CASE.matches(n.relayWeightsPublicKey),
                "${n.name} relay weights key is not 64 hex characters"
            )
        }
        val keys = listOf(mainnet, testnet).flatMap { listOf(it.signingPublicKey, it.relayWeightsPublicKey) }
        assertEquals(4, keys.map { it.lowercase() }.toSet().size, "a signing or relay weights key is shared")
    }

    @Test
    fun relay_lists_share_no_relay_between_networks() {
        assertTrue(
            mainnet.relayUrls
                .split(",")
                .intersect(testnet.relayUrls.split(",").toSet())
                .isEmpty(),
            "a relay is listed on both networks"
        )
    }

    @Test
    fun fee_recipient_is_set() {
        assertTrue(
            HEX_64.matches(AppConfig.Near.FEE_RECIPIENT),
            "NEAR fee recipient is not 64 lowercase hex characters"
        )
    }

    @Test
    fun mainnet_and_testnet_differ() {
        assertNotEquals(mainnet.gatewayHost, testnet.gatewayHost, "gateway host is shared")
        assertNotEquals(mainnet.relayUrl, testnet.relayUrl, "relay URL is shared")
        assertNotEquals(mainnet.keysDnsName, testnet.keysDnsName, "keys DNS name is shared")
        assertNotEquals(mainnet.signingPublicKey, testnet.signingPublicKey, "signing key is shared")
    }

    @Test
    fun independent_relays_are_well_formed() {
        val digests = AppConfig.Ohttp.INDEPENDENT_RELAY_URL_SHA256.split(",")
        assertTrue(
            digests.size in 1..MAX_INDEPENDENT_RELAYS,
            "INDEPENDENT_RELAY_URL_SHA256 has ${digests.size} entries"
        )
        digests.forEachIndexed { index, digest ->
            assertTrue(HEX_64.matches(digest), "INDEPENDENT_RELAY_URL_SHA256 entry #$index is not 64 lowercase hex")
        }
        assertEquals(digests.size, digests.toSet().size, "INDEPENDENT_RELAY_URL_SHA256 lists a digest twice")
        assertEquals(
            digests.toSet(),
            LightWalletEndpointProvider.parseRelayDigests(AppConfig.Ohttp.INDEPENDENT_RELAY_URL_SHA256),
            "the app does not read INDEPENDENT_RELAY_URL_SHA256 as listed"
        )
    }

    @Test
    fun relays_are_the_independent_ones() {
        listOf(mainnet, testnet).forEach { n ->
            (listOf(n.relayUrl) + n.relayUrls.split(",")).forEachIndexed { index, relay ->
                assertTrue(
                    CANONICAL_RELAY_URL.matches(relay),
                    "${n.name} relay #$index is not in the form the SDK returns (lower-case host, no port, " +
                        "no trailing slash): its digest would never match on a device"
                )
                assertTrue(
                    LightWalletEndpointProvider.isIndependentRelay(relay),
                    "${n.name} relay #$index digest is not in INDEPENDENT_RELAY_URL_SHA256: " +
                        "the release would not be marked private"
                )
            }
        }
    }

    @Test
    fun fee_recipient_is_unchanged() {
        assertEquals(
            FEE_RECIPIENT_SHA256,
            LightWalletEndpointProvider.sha256Hex(AppConfig.Near.FEE_RECIPIENT),
            "NEAR fee recipient differs from the one the app used before app-config"
        )
    }
}
