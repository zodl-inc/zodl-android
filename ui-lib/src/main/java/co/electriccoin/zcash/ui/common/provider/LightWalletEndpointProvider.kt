package co.electriccoin.zcash.ui.common.provider

import android.app.Application
import cash.z.ecc.android.sdk.model.ZcashNetwork
import cash.z.ecc.android.sdk.util.OhttpCodecFactory
import cash.z.ecc.sdk.type.fromResources
import co.electriccoin.lightwallet.client.LightWalletClient
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import co.electriccoin.zcash.spackle.Twig
import com.zodl.appconfig.AppConfig
import java.net.URI
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

// TODO [#1273]: Add ChooseServer Tests #1273
// TODO [#1273]: https://github.com/Electric-Coin-Company/zashi-android/issues/1273
class LightWalletEndpointProvider(
    private val application: Application
) {
    private val isMainnet: Boolean
        get() = ZcashNetwork.fromResources(application) == ZcashNetwork.Mainnet

    /**
     * Every built-in endpoint, default first: the OHTTP gateway (tier 0, the default and the
     * preferred transport), when this build configured one, followed by the clearnet lightwalletd
     * tier. This is what the server picker lists and what the fastest-servers benchmark measures.
     * Automatic mode never chooses among these by speed — see
     * [co.electriccoin.zcash.ui.common.model.ServerFallbackPolicy]: it stays on OHTTP and, when the
     * gateway is unreachable, reports that to the user instead of switching to clearnet on its own.
     */
    fun getEndpoints(): List<LightWalletEndpoint> = listOfNotNull(getOhttpEndpoint()) + getFallbackEndpoints()

    /**
     * The OHTTP (RFC 9458) gateway of this network, or null when this build has OHTTP off for it. The
     * SDK routes gRPC HPKE-encrypted through a relay to it: the relay sees the device IP but not the content,
     * the gateway/lightwalletd see the content but not the IP. Its host is the one the app installed in the
     * SDK at startup ([OhttpBuildConfiguration], read back with [LightWalletClient.ohttpGatewayHost]), so the
     * list shows exactly what the SDK routes.
     */
    fun getOhttpEndpoint(): LightWalletEndpoint? =
        LightWalletClient.ohttpGatewayHost(isTestnet = !isMainnet)?.let {
            LightWalletEndpoint(host = it, port = GATEWAY_PORT, isSecure = true)
        }

    /** Whether this build has an OHTTP gateway for this network. */
    fun hasOhttpGateway(): Boolean = getOhttpEndpoint() != null

    /**
     * The OHTTP gateway ([getOhttpEndpoint]). Without one, the first clearnet server: the wallet then uses the
     * normal clearnet server selection instead of an endpoint the SDK cannot route.
     */
    fun getDefaultEndpoint(): LightWalletEndpoint = getOhttpEndpoint() ?: getFallbackEndpoints().first()

    /**
     * Clearnet lightwalletd servers (the pre-OHTTP built-in list). Used ONLY when the user picks
     * one explicitly in Manual mode; Automatic mode never falls back to them on its own. They see
     * the device IP unless Tor is on; with Tor on the sync engine routes every call to them — block
     * download included — through Tor.
     */
    fun getFallbackEndpoints(): List<LightWalletEndpoint> =
        if (isMainnet) {
            listOf(
                LightWalletEndpoint(host = "zec.rocks", port = 443, isSecure = true),
                LightWalletEndpoint(host = "na.zec.rocks", port = 443, isSecure = true),
                LightWalletEndpoint(host = "sa.zec.rocks", port = 443, isSecure = true),
                LightWalletEndpoint(host = "eu.zec.rocks", port = 443, isSecure = true),
                LightWalletEndpoint(host = "ap.zec.rocks", port = 443, isSecure = true),
                LightWalletEndpoint(host = "us.zec.stardust.rest", port = 443, isSecure = true),
                LightWalletEndpoint(host = "eu.zec.stardust.rest", port = 443, isSecure = true),
            )
        } else {
            listOf(
                LightWalletEndpoint(host = "testnet.zec.rocks", port = 443, isSecure = true),
            )
        }

    /** True for a Zodl OHTTP gateway, i.e. an endpoint the SDK reaches over OHTTP. */
    fun isOhttpGateway(endpoint: LightWalletEndpoint): Boolean = isOhttpGatewayHost(endpoint.host)

    /**
     * The host of the relay this build reaches [gatewayHost] through, or null when it has none (OHTTP is then
     * off for that gateway) or it cannot be determined. It comes from the same codec as [usesIndependentRelay].
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun relayHostFor(gatewayHost: String): String? =
        try {
            OhttpCodecFactory.create().relayUrlFor(gatewayHost)?.let { URI(it).host }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Twig.warn(e) { "Could not tell which OHTTP relay is in use" }
            null
        }

    /**
     * False when this build can reach [gatewayHost] through any relay its operator also runs (a relay simulator
     * configured for a QA build), or when that cannot be determined. Every relay of the gateway's list counts,
     * because the SDK draws each request's relay from the whole list. The SDK leaves this to the app, which
     * chose the relays: the relays operated independently of the gateway are listed in the app-config value
     * `AppConfig.Ohttp.INDEPENDENT_RELAY_URL_SHA256`.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun usesIndependentRelay(gatewayHost: String): Boolean =
        try {
            areIndependentRelays(OhttpCodecFactory.create().relaysFor(gatewayHost))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Twig.warn(e) { "Could not tell whether the OHTTP relay is independent" }
            false
        }

    fun getDecommissionedHosts(): Set<String> =
        setOf(
            "jp.zec.stardust.rest",
            "eu2.zec.stardust.rest",
        )

    companion object {
        /**
         * Exactly the SDK's own decision (exact host match, no prefix or suffix matching), so a custom
         * host that the SDK would dial as plain gRPC is never labelled private.
         */
        fun isOhttpGatewayHost(host: String): Boolean =
            LightWalletClient.isOhttpGateway(LightWalletEndpoint(host = host, port = GATEWAY_PORT, isSecure = true))

        /** Whether [host] is the testnet gateway of this build's OHTTP configuration. */
        fun isTestnetGatewayHost(host: String): Boolean = host == LightWalletClient.ohttpGatewayHost(isTestnet = true)

        private const val GATEWAY_PORT = 443

        /**
         * True when [relayUrl] is one of the independently operated relays. They are listed as SHA-256 digests
         * of their exact URL, not as URLs, so this source does not publish the addresses (the URL is still in
         * the shipped app and visible in DNS and SNI). Any other value (a relay simulator, a trailing slash,
         * another letter case) is reported as not private.
         *
         * The digests come from the app-config value `INDEPENDENT_RELAY_URL_SHA256`, which has a source of its own,
         * apart from the relay lists: a QA build whose relay list holds a relay simulator still gets the production
         * list, so that relay is reported as not private.
         */
        internal fun isIndependentRelay(
            relayUrl: String,
            independentRelayDigests: Set<String> = INDEPENDENT_RELAY_URL_SHA256,
        ): Boolean = sha256Hex(relayUrl) in independentRelayDigests

        /** True when [relayUrls] is not empty and every entry is one of the independently operated relays. */
        internal fun areIndependentRelays(
            relayUrls: List<String>,
            independentRelayDigests: Set<String> = INDEPENDENT_RELAY_URL_SHA256,
        ): Boolean = relayUrls.isNotEmpty() && relayUrls.all { isIndependentRelay(it, independentRelayDigests) }

        internal fun sha256Hex(value: String): String =
            MessageDigest
                .getInstance("SHA-256")
                .digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        /**
         * The digests of [value], comma-separated SHA-256 digests of 64 lower-case hex digits. Fails safe: a blank
         * value, or one with any entry that is not such a digest, gives the empty set, so no relay counts as
         * independent and the connection is not shown as private.
         */
        internal fun parseRelayDigests(value: String): Set<String> {
            val entries = value.split(",")
            return if (value.isNotBlank() && entries.all { SHA256_HEX.matches(it) }) entries.toSet() else emptySet()
        }

        private val SHA256_HEX = Regex("^[0-9a-f]{64}$")

        /** The independently operated relays of both networks, from app-config. */
        private val INDEPENDENT_RELAY_URL_SHA256: Set<String> by lazy {
            parseRelayDigests(AppConfig.Ohttp.INDEPENDENT_RELAY_URL_SHA256)
        }

        /** The gateway hosts of this build, mainnet then testnet; empty when it has OHTTP off. */
        val gatewayHosts: List<String>
            get() = listOfNotNull(LightWalletClient.ohttpGatewayHost(false), LightWalletClient.ohttpGatewayHost(true))
    }
}
