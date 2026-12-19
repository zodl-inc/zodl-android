package co.electriccoin.zcash.ui.common.model.voting

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ChainDtoTest {
    @Test
    fun chainRoundSourcesProposalIdentityFromChainResponse() {
        val round =
            makeRound(
                proposals =
                    listOf(
                        makeProposal(
                            id = 2,
                            options =
                                listOf(
                                    ChainVoteOptionDto(label = "No", index = 1),
                                    ChainVoteOptionDto(label = "Yes", index = 0)
                                )
                        ),
                        makeProposal(
                            id = 3,
                            options =
                                listOf(
                                    ChainVoteOptionDto(label = "Abstain", index = 0),
                                    ChainVoteOptionDto(label = "Approve", index = 1)
                                )
                        )
                    )
            ).toVotingRound()

        assertEquals(listOf(2, 3), round.proposals.map(Proposal::id))
        assertEquals(
            listOf(1, 0),
            round.proposals
                .first()
                .options
                .map(VoteOption::id)
        )
        assertEquals(
            listOf(0, 1),
            round.proposals
                .last()
                .options
                .map(VoteOption::id)
        )
    }

    @Test
    fun chainSessionSourcesProposalIdentityFromChainResponse() {
        val session =
            makeRound(
                proposals = listOf(makeProposal(id = 2))
            ).toVotingSession()

        assertEquals(listOf(2), session.proposals.map(Proposal::id))
    }

    @Test
    fun chainRoundRejectsEmptyProposalList() {
        assertFailsWith<VotingConfigException> {
            makeRound(proposals = emptyList()).toVotingRound()
        }
    }

    @Test
    fun chainRoundRejectsTooManyProposals() {
        assertFailsWith<VotingConfigException> {
            makeRound(
                proposals = (1..51).map { index -> makeProposal(id = index) }
            ).toVotingRound()
        }
    }

    @Test
    fun chainRoundRejectsProposalIdsOutsideBounds() {
        listOf(0, 51).forEach { proposalId ->
            assertFailsWith<VotingConfigException> {
                makeRound(
                    proposals = listOf(makeProposal(id = proposalId))
                ).toVotingRound()
            }
        }
    }

    @Test
    fun chainRoundRejectsDuplicateProposalIds() {
        assertFailsWith<VotingConfigException> {
            makeRound(
                proposals =
                    listOf(
                        makeProposal(id = 1),
                        makeProposal(id = 1)
                    )
            ).toVotingRound()
        }
    }

    @Test
    fun chainRoundRejectsNonContiguousOptionIndices() {
        assertFailsWith<VotingConfigException> {
            makeRound(
                proposals =
                    listOf(
                        makeProposal(
                            options =
                                listOf(
                                    ChainVoteOptionDto(label = "No", index = 0),
                                    ChainVoteOptionDto(label = "Yes", index = 2)
                                )
                        )
                    )
            ).toVotingRound()
        }
    }

    @Test
    fun chainRoundRejectsInvalidOptionCounts() {
        listOf(
            listOf(ChainVoteOptionDto(label = "Only", index = 0)),
            (0..8).map { index -> ChainVoteOptionDto(label = "Option $index", index = index) }
        ).forEach { options ->
            assertFailsWith<VotingConfigException> {
                makeRound(
                    proposals = listOf(makeProposal(options = options))
                ).toVotingRound()
            }
        }
    }

    @Test
    fun chainRoundRejectsMissingOptionIndicesWhenTheyCreateDuplicates() {
        assertFailsWith<VotingConfigException> {
            makeRound(
                proposals =
                    listOf(
                        makeProposal(
                            options =
                                listOf(
                                    ChainVoteOptionDto(label = "No"),
                                    ChainVoteOptionDto(label = "Yes")
                                )
                        )
                    )
            ).toVotingRound()
        }
    }

    @Test
    fun linksKeepAnAbsoluteHttpsUrlWithAHost() {
        val url = "https://forum.zcashcommunity.com/t/topic/123?x=1#frag"
        val round = makeRound(listOf(makeProposal(forumUrl = url))).copy(discussionUrl = url)

        assertEquals(url, round.toVotingRound().discussionUrl)
        assertEquals(url, round.toVotingSession().discussionUrl)
        assertEquals(
            url,
            round.proposals
                .single()
                .toProposal()
                .forumUrl
        )
    }

    @Test
    fun linksDropEverythingExceptPlainHttps() {
        listOf(
            "http://example.com/topic",
            "javascript:alert(1)",
            "intent://scan/#Intent;scheme=zxing;end",
            "file:///sdcard/secret",
            "https:///path-without-host",
            "https://user:pass@example.com/topic",
            "https://example.com@evil.example/topic",
            "//example.com/topic",
            "example.com/topic",
            "https://exa mple.com/",
            "",
        ).forEach { link ->
            val round = makeRound(listOf(makeProposal(forumUrl = link))).copy(discussionUrl = link)

            assertNull(round.toVotingRound().discussionUrl, link)
            assertNull(round.toVotingSession().discussionUrl, link)
            assertNull(
                round.proposals
                    .single()
                    .toProposal()
                    .forumUrl,
                link
            )
        }
    }

    private fun makeRound(
        proposals: List<ChainProposalDto>
    ): ChainRoundDto =
        ChainRoundDto(
            voteRoundId = "00".repeat(32),
            title = "Round",
            snapshotHeight = 100,
            voteEndTime = 200,
            proposals = proposals
        )

    private fun makeProposal(
        id: Int = 1,
        options: List<ChainVoteOptionDto> =
            listOf(
                ChainVoteOptionDto(label = "No", index = 0),
                ChainVoteOptionDto(label = "Yes", index = 1)
            ),
        forumUrl: String? = null
    ): ChainProposalDto =
        ChainProposalDto(
            id = id,
            title = "Proposal $id",
            options = options,
            forumUrl = forumUrl
        )
}
