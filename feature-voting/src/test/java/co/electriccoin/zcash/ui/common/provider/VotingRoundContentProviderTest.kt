package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.lightwallet.client.OhttpHttpClient
import co.electriccoin.zcash.configuration.model.map.Configuration
import co.electriccoin.zcash.ui.common.model.voting.ChainActiveRoundResponse
import co.electriccoin.zcash.ui.common.model.voting.ChainProposalDto
import co.electriccoin.zcash.ui.common.model.voting.ChainRoundDto
import co.electriccoin.zcash.ui.common.model.voting.ChainRoundsResponse
import co.electriccoin.zcash.ui.common.model.voting.ChainVoteOptionDto
import co.electriccoin.zcash.ui.common.model.voting.RoundAuthenticator
import co.electriccoin.zcash.ui.common.model.voting.RoundContentVerifier
import co.electriccoin.zcash.ui.common.model.voting.VotingPirLayout
import co.electriccoin.zcash.ui.common.model.voting.VotingRouteDecision
import co.electriccoin.zcash.ui.common.model.voting.VotingServiceConfig
import co.electriccoin.zcash.ui.common.repository.ConfigurationRepository
import co.electriccoin.zcash.ui.common.repository.VotingChainConfigRepository
import co.electriccoin.zcash.ui.common.repository.VotingChainConfigSelection
import co.electriccoin.zcash.ui.common.repository.VotingChainConfigState
import co.electriccoin.zcash.ui.common.repository.VotingCustomChainConfig
import com.google.crypto.tink.subtle.Ed25519Sign
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.lang.reflect.Proxy
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * Proves that [KtorVotingApiProvider.fetchAllRounds] applies [RoundContentVerifier] on top of the
 * signature check: a round whose signed id and `ea_pk` are fine but whose proposals or
 * option labels were altered by the vote server is dropped.
 */
class VotingRoundContentProviderTest {
    private val keyPair = Ed25519Sign.KeyPair.newKeyPair()
    private val signer = Ed25519Sign(keyPair.privateKey)

    @Test
    fun roundWhoseContentMatchesTheSignedIdIsReturned() =
        runBlocking {
            val result = fetch(serverRound(originalProposals(), hashOf(originalProposals())))

            assertEquals(listOf(ROUND_ID_HEX), result.map { it.round.id })
            assertEquals(
                listOf("Yes", "No"),
                result
                    .single()
                    .round.proposals
                    .single()
                    .options
                    .map { it.label }
            )
        }

    @Test
    fun swappedLabelsWithTheOriginalProposalsHashAreDropped() =
        runBlocking {
            val derivations = mutableListOf<ByteArray>()
            val result =
                fetch(
                    serverRound(swappedLabelProposals(), hashOf(originalProposals())),
                    onDerive = { derivations += it }
                )

            assertEquals(emptyList(), result.map { it.round.id })
            // The proposals hash check alone rejects it: the round id derivation is never reached.
            assertEquals(0, derivations.size)
        }

    @Test
    fun swappedLabelsWithARecomputedProposalsHashAreDroppedBecauseTheDerivedIdDiffers() =
        runBlocking {
            val derivations = mutableListOf<ByteArray>()
            val result =
                fetch(
                    serverRound(swappedLabelProposals(), hashOf(swappedLabelProposals())),
                    onDerive = { derivations += it }
                )

            assertEquals(emptyList(), result.map { it.round.id })
            // The hash check passed, so the verifier reached the round id derivation.
            assertEquals(1, derivations.size)
            assertContentEquals(hashOf(swappedLabelProposals()), derivations.single())
        }

    @Test
    fun changedOptionDescriptionWithTheOriginalProposalsHashIsDropped() =
        runBlocking {
            val derivations = mutableListOf<ByteArray>()
            val result =
                fetch(
                    serverRound(changedDescriptionProposals(), hashOf(originalProposals())),
                    onDerive = { derivations += it }
                )

            assertEquals(emptyList(), result.map { it.round.id })
            // The proposals hash check alone rejects it: the round id derivation is never reached.
            assertEquals(0, derivations.size)
        }

    @Test
    fun changedOptionDescriptionWithARecomputedProposalsHashIsDropped() =
        runBlocking {
            val result = fetch(serverRound(changedDescriptionProposals(), hashOf(changedDescriptionProposals())))

            assertEquals(emptyList(), result.map { it.round.id })
        }

    @Test
    fun activeRoundWhoseContentMatchesIsReturned() =
        runBlocking {
            val session =
                newProvider(serverRound(originalProposals(), hashOf(originalProposals())), onDerive = {})
                    .fetchActiveVotingSession(decision = DIRECT)

            assertEquals(ROUND_ID_HEX, session?.voteRoundId?.joinToString("") { "%02x".format(it) })
        }

    @Test
    fun activeRoundWithSwappedLabelsIsHiddenLikeNoActiveRound() =
        runBlocking {
            val session =
                newProvider(serverRound(swappedLabelProposals(), hashOf(originalProposals())), onDerive = {})
                    .fetchActiveVotingSession(decision = DIRECT)

            assertEquals(null, session)
        }

    private class Fetched(
        val round: co.electriccoin.zcash.ui.common.model.voting.VotingRound
    )

    private suspend fun fetch(
        round: ChainRoundDto,
        onDerive: (ByteArray) -> Unit = {}
    ): List<Fetched> {
        val provider = newProvider(round, onDerive)
        return provider.fetchAllRounds(decision = DIRECT).rounds.map(::Fetched)
    }

    private fun newProvider(
        round: ChainRoundDto,
        onDerive: (ByteArray) -> Unit
    ): KtorVotingApiProvider {
        val roundsBody = Json.encodeToString(ChainRoundsResponse(rounds = listOf(round)))
        val activeBody = Json.encodeToString(ChainActiveRoundResponse(round = round))
        val dynamicBody = Json.encodeToString(dynamicConfig())
        val staticBody = staticConfig()
        return KtorVotingApiProvider(
            httpClientProvider =
                object : HttpClientProvider {
                    override suspend fun isTorEnabled(): Boolean = false

                    override suspend fun createOhttp(): OhttpHttpClient = passthroughOhttpClient { create() }

                    override suspend fun supportsKtorTimeouts(): Boolean = true

                    override suspend fun createTor(): HttpClient = create()

                    override suspend fun create(tor: Boolean): HttpClient = create()

                    override suspend fun create(): HttpClient =
                        HttpClient(
                            MockEngine { request ->
                                val body =
                                    when (request.url.encodedPath) {
                                        "/static-voting-config.json" -> staticBody
                                        "/dynamic-voting-config.json" -> dynamicBody
                                        "/shielded-vote/v1/rounds" -> roundsBody
                                        "/shielded-vote/v1/rounds/active" -> activeBody
                                        else -> null
                                    }
                                if (body == null) {
                                    respond(content = "not found", status = HttpStatusCode.NotFound)
                                } else {
                                    respond(
                                        content = body,
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                                    )
                                }
                            },
                        ) {
                            expectSuccess = true
                            install(ContentNegotiation) { json() }
                        }
                },
            configurationRepository = NoConfigurationRepository,
            votingChainConfigRepository = SingleChainConfigRepository,
            votingCryptoClient = derivingCryptoClient(onDerive),
        )
    }

    /** The native derivation stand-in: it returns the signed id only for the original proposals hash. */
    private fun derivingCryptoClient(onDerive: (ByteArray) -> Unit): VotingCryptoClient =
        Proxy.newProxyInstance(
            VotingCryptoClient::class.java.classLoader,
            arrayOf(VotingCryptoClient::class.java),
        ) { _, method, args ->
            check(method.name == "deriveRoundId") { "Unexpected VotingCryptoClient call: ${method.name}" }
            val proposalsHash = args[2] as ByteArray
            onDerive(proposalsHash)
            if (proposalsHash.contentEquals(hashOf(originalProposals()))) ROUND_ID_BYTES else OTHER_ROUND_ID_BYTES
        } as VotingCryptoClient

    private fun dynamicConfig(): VotingServiceConfig {
        val payload =
            requireNotNull(RoundAuthenticator.signingPayloadV2(ROUND_ID_HEX, EA_PK_BYTES, PIR_LAYOUT)) {
                "round id, ea_pk and layout must produce a signable payload"
            }
        return VotingServiceConfig(
            voteServers = listOf(VotingServiceConfig.ServiceEndpoint("https://vote.example.com", "vote")),
            pirEndpoints = listOf(VotingServiceConfig.ServiceEndpoint("https://pir.example.com", "pir")),
            pirLayout = PIR_LAYOUT,
            supportedVersions =
                VotingServiceConfig.SupportedVersions(
                    pir = listOf("v0"),
                    voteProtocol = "v0",
                    tally = "v0",
                    voteServer = "v1"
                ),
            rounds =
                mapOf(
                    ROUND_ID_HEX to
                        VotingServiceConfig.RoundEntry(
                            authVersion = RoundAuthenticator.AUTH_VERSION_V2,
                            eaPk = EA_PK_BASE64,
                            signatures =
                                listOf(
                                    VotingServiceConfig.Signature(
                                        keyId = KEY_ID,
                                        alg = "ed25519",
                                        sig = base64(signer.sign(payload))
                                    )
                                )
                        )
                )
        )
    }

    private fun staticConfig(): String =
        """
        {
          "static_config_version": 1,
          "dynamic_config_url": "https://example.com/dynamic-voting-config.json",
          "trusted_keys": [{"key_id": "$KEY_ID", "alg": "ed25519", "pubkey": "${base64(keyPair.publicKey)}"}]
        }
        """.trimIndent()

    private fun serverRound(
        proposals: List<ChainProposalDto>,
        proposalsHash: ByteArray
    ) = ChainRoundDto(
        voteRoundId = ROUND_ID_HEX,
        title = "Round",
        snapshotHeight = 100,
        snapshotBlockhash = base64(ByteArray(32) { 3 }),
        voteEndTime = 2_000_000_000,
        ceremonyPhaseStart = 1_900_000_000,
        proposals = proposals,
        proposalsHash = base64(proposalsHash),
        eaPk = EA_PK_BASE64,
        ncRoot = base64(ByteArray(32) { 4 }),
        nullifierImtRoot = base64(ByteArray(32) { 5 }),
        createdAtHeight = 10,
    )

    private fun hashOf(proposals: List<ChainProposalDto>): ByteArray =
        RoundContentVerifier.proposalsHash(proposals.map(ChainProposalDto::toProposal))

    private fun originalProposals() =
        listOf(
            ChainProposalDto(
                id = 1,
                title = "Fund the thing?",
                description = "Details",
                options =
                    listOf(
                        ChainVoteOptionDto(label = "Yes", index = 0, description = "Fund it"),
                        ChainVoteOptionDto(label = "No", index = 1),
                    ),
            )
        )

    private fun swappedLabelProposals() =
        listOf(
            originalProposals().single().copy(
                options =
                    listOf(
                        ChainVoteOptionDto(label = "No", index = 0, description = "Fund it"),
                        ChainVoteOptionDto(label = "Yes", index = 1),
                    )
            )
        )

    private fun changedDescriptionProposals() =
        listOf(
            originalProposals().single().copy(
                options =
                    listOf(
                        ChainVoteOptionDto(label = "Yes", index = 0, description = "Do not fund it"),
                        ChainVoteOptionDto(label = "No", index = 1),
                    )
            )
        )

    private object NoConfigurationRepository : ConfigurationRepository {
        override val configurationFlow: StateFlow<Configuration?> = MutableStateFlow(null)
        override val isFlexaAvailable: StateFlow<Boolean?> = MutableStateFlow(false)

        override suspend fun isFlexaAvailable(): Boolean = false
    }

    private object SingleChainConfigRepository : VotingChainConfigRepository {
        private val chainState =
            VotingChainConfigState(
                selected = VotingChainConfigSelection.Custom("test-chain"),
                customChains =
                    listOf(
                        VotingCustomChainConfig(
                            id = "test-chain",
                            name = "Test Chain",
                            pinnedSource = "https://example.com/static-voting-config.json",
                        ),
                    ),
            )
        override val state: StateFlow<VotingChainConfigState> = MutableStateFlow(chainState)

        override suspend fun get(): VotingChainConfigState = chainState

        override suspend fun selectDefault() = Unit

        override suspend fun selectCustom(id: String) = Unit

        override suspend fun addCustom(
            name: String,
            pinnedSource: String,
        ): VotingCustomChainConfig = error("unused")

        override suspend fun updateCustom(
            id: String,
            name: String,
            pinnedSource: String,
        ) = Unit

        override suspend fun deleteCustom(id: String) = Unit
    }

    private companion object {
        const val KEY_ID = "round-content-test"
        val DIRECT = VotingRouteDecision(isTor = false, isCustomServer = true)
        val PIR_LAYOUT = VotingPirLayout(pirDepth = 19, tier0Layers = 12, tier1Layers = 7, polyLen = 4096)
        val ROUND_ID_BYTES = ByteArray(32) { (it + 1).toByte() }
        val OTHER_ROUND_ID_BYTES = ByteArray(32) { (it + 2).toByte() }
        val ROUND_ID_HEX = ROUND_ID_BYTES.joinToString("") { "%02x".format(it) }
        val EA_PK_BYTES = ByteArray(32) { 9 }
        val EA_PK_BASE64 = base64(EA_PK_BYTES)

        fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    }
}
