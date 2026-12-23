package co.electriccoin.zcash.ui.common.model.voting

import kotlinx.serialization.json.Json
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

/**
 * Pins the proposals hash against a real finalized round taken verbatim from the production vote
 * chain (`GET /shielded-vote/v1/rounds`, round `Fu7368d+DgT7HHMpq/zDkPSgwAKWRnHrs2CRSj5aPxE=`).
 * The publisher omits `index` for option 0, which the wallet decodes as 0; this proves that decoding
 * still serializes to the exact bytes the publisher hashed.
 */
class RoundContentVerifierFixtureTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun realRoundWithOmittedOptionIndexHashesToTheServersProposalsHash() {
        val text =
            requireNotNull(javaClass.getResourceAsStream("/voting/finalized_round_missing_option_index.json")) {
                "fixture missing"
            }.bufferedReader().use { it.readText() }
        val dto = json.decodeFromString<ChainRoundDto>(text)
        // The fixture must keep exercising the interesting inputs.
        assertTrue(dto.proposals.any { proposal -> proposal.options.any { it.index == null } })
        assertTrue(dto.proposals.any { proposal -> proposal.options.any { !it.description.isNullOrEmpty() } })

        val session = dto.toVotingSession()

        assertContentEquals(
            Base64.getDecoder().decode(dto.proposalsHash),
            RoundContentVerifier.proposalsHash(session.proposals)
        )
    }
}
