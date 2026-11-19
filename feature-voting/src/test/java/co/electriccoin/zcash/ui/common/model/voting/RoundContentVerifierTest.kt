package co.electriccoin.zcash.ui.common.model.voting

import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RoundContentVerifierTest {
    @Test
    fun proposalsHashMatchesJavaScriptJsonStringify() {
        // Expected values come from Node: crypto.createHash("sha256").update(JSON.stringify(proposals)).
        val expected = "0a8451942c3f39083a2991e19bce95a3fc2a07fc359fc444a4c793d47f9176da"

        assertEquals(expected, RoundContentVerifier.proposalsHash(trickyProposals()).toHex())
    }

    @Test
    fun proposalsHashMatchesTheVectorTheIosAppPins() {
        // Same proposals and golden hash as zodlTests/VotingTests/RoundContentVerifierTests.swift, so both
        // wallets prove they serialize to identical bytes. Expected value comes from Node's JSON.stringify.
        val proposals =
            listOf(
                Proposal(
                    id = 1,
                    title = "Say \"hi\" \\ / é 日本 \uD83D\uDE00 \u2028",
                    description = "line1\nline2\ttab \u0001 \u007f \b \u000C",
                    options =
                        listOf(
                            VoteOption(id = 0, label = "Yes"),
                            VoteOption(id = 1, label = "No", description = "nope <&>"),
                            VoteOption(id = 2, label = "Abstain")
                        )
                ),
                Proposal(
                    id = 2,
                    title = "B",
                    description = "",
                    options =
                        listOf(
                            VoteOption(id = 0, label = "A"),
                            VoteOption(id = 1, label = "B", description = "")
                        )
                )
            )

        assertEquals(
            "3dfbea0ed9e77776ad318a267d0cc7e0bc80c2fc5507adf9a59d1f8486a0cb60",
            RoundContentVerifier.proposalsHash(proposals).toHex()
        )
    }

    @Test
    fun canonicalJsonLeavesOutAnEmptyOptionDescriptionButKeepsAnEmptyProposalDescription() {
        val json =
            RoundContentVerifier.canonicalProposalsJson(
                listOf(
                    Proposal(
                        id = 7,
                        title = "T",
                        description = "",
                        options =
                            listOf(
                                VoteOption(id = 0, label = "A", description = ""),
                                VoteOption(id = 1, label = "B", description = null)
                            )
                    )
                )
            )

        assertEquals(
            """[{"id":7,"title":"T","description":"","options":[{"index":0,"label":"A"},{"index":1,"label":"B"}]}]""",
            json
        )
    }

    @Test
    fun consistentSessionIsAccepted() =
        runTest {
            val session = session()

            assertEquals(
                RoundContentVerifier.Result.CONSISTENT,
                RoundContentVerifier.check(session, deriverReturning(session.voteRoundId))
            )
        }

    @Test
    fun deriverReceivesTheSessionFieldsAndTheRecomputedProposalsHash() =
        runTest {
            val session = session()
            var seen: List<Any?>? = null

            RoundContentVerifier.check(session) { height, blockhash, proposalsHash, endTime, nf, nc ->
                seen = listOf(height, blockhash, proposalsHash, endTime, nf, nc)
                session.voteRoundId
            }

            val args = requireNotNull(seen)
            assertEquals(session.createdAtHeight, args[0])
            assertContentEquals(session.snapshotBlockhash, args[1] as ByteArray)
            assertContentEquals(RoundContentVerifier.proposalsHash(session.proposals), args[2] as ByteArray)
            assertEquals(session.voteEndTime.epochSecond, args[3])
            assertContentEquals(session.nullifierIMTRoot, args[4] as ByteArray)
            assertContentEquals(session.ncRoot, args[5] as ByteArray)
        }

    @Test
    fun swappedLabelIsRejectedEvenWhenTheServerKeepsItsOwnHash() =
        runTest {
            val honest = session()
            val swapped =
                honest.copy(
                    proposals =
                        honest.proposals.map { proposal ->
                            proposal.copy(
                                options =
                                    proposal.options.map { option ->
                                        when (option.label) {
                                            "Yes" -> option.copy(label = "No")
                                            "No" -> option.copy(label = "Yes")
                                            else -> option
                                        }
                                    }
                            )
                        }
                )

            assertEquals(
                RoundContentVerifier.Result.PROPOSALS_HASH_MISMATCH,
                RoundContentVerifier.check(swapped, deriverReturning(swapped.voteRoundId))
            )
        }

    @Test
    fun changedOptionDescriptionIsRejectedEvenWhenTheServerKeepsItsOwnHash() =
        runTest {
            val honest = session()
            val changed =
                honest.copy(
                    proposals =
                        honest.proposals.map { proposal ->
                            proposal.copy(
                                options =
                                    proposal.options.map { it.copy(description = "Sends everything to the attacker") }
                            )
                        }
                )

            assertEquals(
                RoundContentVerifier.Result.PROPOSALS_HASH_MISMATCH,
                RoundContentVerifier.check(changed, deriverReturning(changed.voteRoundId))
            )
        }

    @Test
    fun changedProposalTitleIsRejectedEvenWhenTheServerKeepsItsOwnHash() =
        runTest {
            val honest = session()
            val changed = honest.copy(proposals = honest.proposals.map { it.copy(title = "Send all funds") })

            assertEquals(
                RoundContentVerifier.Result.PROPOSALS_HASH_MISMATCH,
                RoundContentVerifier.check(changed, deriverReturning(changed.voteRoundId))
            )
        }

    @Test
    fun changedProposalIdIsRejectedEvenWhenTheServerKeepsItsOwnHash() =
        runTest {
            val honest = session()
            val changed = honest.copy(proposals = honest.proposals.map { it.copy(id = it.id + 1) })

            assertEquals(
                RoundContentVerifier.Result.PROPOSALS_HASH_MISMATCH,
                RoundContentVerifier.check(changed, deriverReturning(changed.voteRoundId))
            )
        }

    @Test
    fun serverThatRecomputesItsHashForSwappedLabelsIsRejectedByTheRoundId() =
        runTest {
            val honest = session()
            val swappedProposals =
                honest.proposals.map { it.copy(options = it.options.map { o -> o.copy(label = o.label.reversed()) }) }
            // The server hands out a hash that matches its swapped labels, but cannot forge the round id.
            val forged =
                honest.copy(
                    proposals = swappedProposals,
                    proposalsHash = RoundContentVerifier.proposalsHash(swappedProposals)
                )
            // The chain's derivation over the forged content gives a different id than the signed one.
            val chainDeriver = deriverReturning(ByteArray(32) { 9 })

            assertEquals(
                RoundContentVerifier.Result.ROUND_ID_MISMATCH,
                RoundContentVerifier.check(forged, chainDeriver)
            )
        }

    @Test
    fun malformedRoundIsRejectedWhenTheNativeLayerThrows() =
        runTest {
            val session = session()

            assertEquals(
                RoundContentVerifier.Result.ROUND_ID_MISMATCH,
                RoundContentVerifier.check(session) { _, _, _, _, _, _ ->
                    throw IllegalArgumentException("nc_root is not a canonical Pallas field element")
                }
            )
        }

    @Test
    fun cancellationIsNotSwallowed() =
        runTest {
            assertFailsWith<CancellationException> {
                RoundContentVerifier.check(session()) { _, _, _, _, _, _ -> throw CancellationException() }
            }
        }

    private fun deriverReturning(roundId: ByteArray) =
        RoundContentVerifier.RoundIdDeriver { _, _, _, _, _, _ -> roundId }

    private fun trickyProposals() =
        listOf(
            Proposal(
                id = 1,
                title = "Say \"hi\" \\ / é 日本 😀  ",
                description = "line1\nline2\ttab \u0001 \u007f",
                options =
                    listOf(
                        VoteOption(id = 0, label = "Yes"),
                        VoteOption(id = 1, label = "No", description = "nope <&>"),
                        VoteOption(id = 2, label = "Abstain")
                    )
            ),
            Proposal(
                id = 2,
                title = "B",
                description = "",
                options = listOf(VoteOption(id = 0, label = "A \uD800 lone"))
            )
        )

    private fun session(): VotingSession {
        val proposals =
            listOf(
                Proposal(
                    id = 1,
                    title = "Proposal",
                    description = "Proposal description",
                    options = listOf(VoteOption(id = 0, label = "No"), VoteOption(id = 1, label = "Yes"))
                )
            )
        return VotingSession(
            voteRoundId = ByteArray(32) { 1 },
            snapshotHeight = 1,
            snapshotBlockhash = ByteArray(32) { 2 },
            proposalsHash = RoundContentVerifier.proposalsHash(proposals),
            voteEndTime = Instant.parse("2026-05-05T12:10:00Z"),
            ceremonyStart = Instant.parse("2026-05-05T12:00:00Z"),
            eaPK = ByteArray(32) { 4 },
            vkZkp1 = ByteArray(32) { 5 },
            vkZkp2 = ByteArray(32) { 6 },
            vkZkp3 = ByteArray(32) { 7 },
            ncRoot = ByteArray(32) { 8 },
            nullifierIMTRoot = ByteArray(32) { 9 },
            creator = "creator",
            title = "Voting Round",
            description = "Voting round description",
            discussionUrl = null,
            proposals = proposals,
            status = SessionStatus.ACTIVE,
            createdAtHeight = 42
        )
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
