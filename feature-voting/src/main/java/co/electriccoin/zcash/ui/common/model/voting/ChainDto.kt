@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package co.electriccoin.zcash.ui.common.model.voting

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonIgnoreUnknownKeys
import java.net.URI
import java.time.Instant
import java.util.Base64

@Serializable
@JsonIgnoreUnknownKeys
data class ChainRoundsResponse(
    val rounds: List<ChainRoundDto>? = null
)

@Serializable
@JsonIgnoreUnknownKeys
data class ChainActiveRoundResponse(
    val round: ChainRoundDto? = null
)

@Serializable
data class ChainTxResponse(
    val tx: ChainTxDto? = null
)

@Serializable
data class ChainTxDto(
    val hash: String = "",
    val confirmed: Boolean = false,
)

@Serializable
@JsonIgnoreUnknownKeys
data class ChainCommitmentTreeLatestResponse(
    val tree: ChainCommitmentTreeLatestDto
)

@Serializable
@JsonIgnoreUnknownKeys
data class ChainCommitmentTreeLatestDto(
    val height: Long = 0,
    @SerialName("next_index") val nextIndex: Long = 0,
)

@Serializable
@JsonIgnoreUnknownKeys
data class ChainCommitmentTreeLeavesResponse(
    val blocks: List<ChainCommitmentTreeLeafBlockDto> = emptyList(),
    @SerialName("next_from_height") val nextFromHeight: Long = 0
) {
    fun toModel() =
        CommitmentTreeLeafPage(
            blocks = blocks.map(ChainCommitmentTreeLeafBlockDto::toModel),
            nextFromHeight = nextFromHeight
        )
}

@Serializable
@JsonIgnoreUnknownKeys
data class ChainCommitmentTreeLeafBlockDto(
    val height: Long,
    @SerialName("start_index") val startIndex: Long = 0,
    val leaves: List<String> = emptyList(),
) {
    fun toModel() =
        CommitmentTreeLeafBlock(
            height = height,
            startIndex = startIndex,
            leavesBase64 = leaves
        )
}

@Serializable
@JsonIgnoreUnknownKeys
data class ChainRoundDto(
    @SerialName("vote_round_id") val voteRoundId: String,
    @SerialName("title") val title: String = "",
    @SerialName("description") val description: String = "",
    @SerialName("snapshot_height") val snapshotHeight: Long,
    @SerialName("snapshot_blockhash") val snapshotBlockhash: String = "",
    @SerialName("vote_end_time") val voteEndTime: Long,
    @SerialName("ceremony_phase_start") val ceremonyPhaseStart: Long = 0,
    @SerialName("status") val status: Int = 1,
    @SerialName("proposals") val proposals: List<ChainProposalDto> = emptyList(),
    @SerialName("proposals_hash") val proposalsHash: String = "",
    @SerialName("ea_pk") val eaPk: String = "",
    @SerialName("vk_zkp1") val vkZkp1: String = "",
    @SerialName("vk_zkp2") val vkZkp2: String = "",
    @SerialName("vk_zkp3") val vkZkp3: String = "",
    @SerialName("nc_root") val ncRoot: String = "",
    @SerialName("nullifier_imt_root") val nullifierImtRoot: String = "",
    @SerialName("creator") val creator: String = "",
    @SerialName("discussion_url") val discussionUrl: String? = null,
    // Cosmos vote-chain height where this round record was created, distinct from snapshotHeight.
    @SerialName("created_at_height") val createdAtHeight: Long = 0,
) {
    fun toVotingRound(): VotingRound {
        val validatedProposals = validatedProposals()
        return VotingRound(
            id = voteRoundId.normalizeRoundId(),
            title = title,
            description = description,
            discussionUrl = discussionUrl.toSafeLinkOrNull(),
            createdAtHeight = createdAtHeight,
            snapshotHeight = snapshotHeight,
            snapshotDate = Instant.ofEpochSecond(ceremonyPhaseStart.takeIf { it > 0 } ?: voteEndTime),
            votingStart = Instant.ofEpochSecond(ceremonyPhaseStart),
            votingEnd = Instant.ofEpochSecond(voteEndTime),
            proposals = validatedProposals,
            status =
                when (status) {
                    1 -> SessionStatus.ACTIVE
                    2 -> SessionStatus.TALLYING
                    3 -> SessionStatus.COMPLETED
                    else -> SessionStatus.CANCELLED
                }
        )
    }

    fun toVotingSession(): VotingSession {
        val validatedProposals = validatedProposals()
        return VotingSession(
            voteRoundId = voteRoundId.decodeBinaryField(),
            snapshotHeight = snapshotHeight,
            snapshotBlockhash = snapshotBlockhash.decodeBinaryField(),
            proposalsHash = proposalsHash.decodeBinaryField(),
            voteEndTime = Instant.ofEpochSecond(voteEndTime),
            ceremonyStart = Instant.ofEpochSecond(ceremonyPhaseStart),
            eaPK = eaPk.decodeBinaryField(),
            vkZkp1 = vkZkp1.decodeBinaryField(),
            vkZkp2 = vkZkp2.decodeBinaryField(),
            vkZkp3 = vkZkp3.decodeBinaryField(),
            ncRoot = ncRoot.decodeBinaryField(),
            nullifierIMTRoot = nullifierImtRoot.decodeBinaryField(),
            creator = creator,
            title = title,
            description = description,
            discussionUrl = discussionUrl.toSafeLinkOrNull(),
            proposals = validatedProposals,
            status =
                when (status) {
                    1 -> SessionStatus.ACTIVE
                    2 -> SessionStatus.TALLYING
                    3 -> SessionStatus.COMPLETED
                    else -> SessionStatus.CANCELLED
                },
            createdAtHeight = createdAtHeight
        )
    }

    private fun validatedProposals(): List<Proposal> =
        proposals
            .map(ChainProposalDto::toProposal)
            .also(::validateChainProposals)
}

@Serializable
@JsonIgnoreUnknownKeys
data class ChainProposalDto(
    @SerialName("id") val id: Int,
    @SerialName("title") val title: String = "",
    @SerialName("description") val description: String = "",
    @SerialName("options") val options: List<ChainVoteOptionDto> = emptyList(),
    @SerialName("zip_number") val zipNumber: String? = null,
    @SerialName("forum_url") val forumUrl: String? = null,
) {
    fun toProposal(): Proposal =
        Proposal(
            id = id,
            title = title,
            description = description,
            options = options.map(ChainVoteOptionDto::toVoteOption),
            zipNumber = zipNumber,
            forumUrl = forumUrl.toSafeLinkOrNull()
        )
}

@Serializable
@JsonIgnoreUnknownKeys
data class ChainVoteOptionDto(
    @SerialName("label") val label: String,
    @SerialName("index") val index: Int? = null,
    @SerialName("description") val description: String? = null,
) {
    fun toVoteOption(): VoteOption =
        VoteOption(
            id = index ?: DEFAULT_MISSING_OPTION_INDEX,
            label = label,
            description = description,
        )
}

private fun validateChainProposals(proposals: List<Proposal>) {
    if (proposals.size !in MIN_PROPOSALS..MAX_PROPOSALS) {
        throw VotingConfigException(
            "proposals must contain between $MIN_PROPOSALS and $MAX_PROPOSALS entries"
        )
    }

    val proposalIds = mutableSetOf<Int>()
    proposals.forEach { proposal ->
        if (proposal.id !in MIN_PROPOSAL_ID..MAX_PROPOSAL_ID) {
            throw VotingConfigException(
                "proposal id must be in the range $MIN_PROPOSAL_ID to $MAX_PROPOSAL_ID"
            )
        }
        if (!proposalIds.add(proposal.id)) {
            throw VotingConfigException("proposal ids must be unique")
        }
        if (proposal.options.size !in MIN_OPTIONS..MAX_OPTIONS) {
            throw VotingConfigException(
                "proposal options must contain between $MIN_OPTIONS and $MAX_OPTIONS entries"
            )
        }

        val optionIds = proposal.options.map(VoteOption::id)
        if (optionIds.toSet().size != optionIds.size) {
            throw VotingConfigException("option index values within a proposal must be unique")
        }
        val expectedOptionIds = 0 until proposal.options.size
        if (optionIds.sorted() != expectedOptionIds.toList()) {
            throw VotingConfigException("option index values within a proposal must be 0-indexed contiguous")
        }
    }
}

/**
 * Links come from the vote server and are not covered by the round id, so only a plain absolute
 * `https` URL with a host and no user-info is kept; anything else is dropped before it can be opened.
 */
internal fun String?.toSafeLinkOrNull(): String? {
    val uri = if (isNullOrEmpty()) null else runCatching { URI(this) }.getOrNull()
    return takeIf {
        uri != null &&
            uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrEmpty() &&
            uri.rawUserInfo == null
    }
}

private fun String.normalizeRoundId(): String {
    val trimmed = trim()
    if (trimmed.isHexEncoded()) {
        return trimmed.lowercase()
    }

    val decoded = runCatching { Base64.getDecoder().decode(trimmed) }.getOrNull()
    return decoded?.toHexString() ?: trimmed
}

private fun String.decodeBinaryField(): ByteArray {
    val trimmed = trim()
    if (trimmed.isEmpty()) return ByteArray(0)
    if (trimmed.isHexEncoded()) return trimmed.hexToBytes()

    return runCatching { Base64.getDecoder().decode(trimmed) }.getOrDefault(ByteArray(0))
}

private fun String.isHexEncoded(): Boolean =
    isNotEmpty() && length % 2 == 0 && all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

private fun String.hexToBytes(): ByteArray =
    chunked(2).map { chunk -> chunk.toInt(HEX_RADIX).toByte() }.toByteArray()

private fun ByteArray.toHexString(): String =
    joinToString(separator = "") { byte -> "%02x".format(byte) }

private const val HEX_RADIX = 16
private const val MIN_PROPOSALS = 1

// Verified against zcash_voting 5.1.0 (Milan's review of PR #6, nit -- the 15->50 widening
// itself was a deliberate, already-documented circuit-driven change, commit 6a381b43a: "The vote
// chain's circuit update (zcash_voting 4.0.0-rc.1, voting-circuits 0.12.0) widens proposal ids
// from 1..=15 to 1..=50", but that commit predates this branch's bump to 5.1.0, so the bound
// needed re-confirming against the new version). MIN_PROPOSAL_ID/MAX_PROPOSAL_ID/MIN_OPTIONS/
// MAX_OPTIONS below match crates.io zcash_voting-5.1.0's own src/types.rs exactly:
// `pub const MIN_PROPOSAL_ID: u32 = 1;` / `pub const MAX_PROPOSAL_ID: u32 = 50;` /
// `pub const MIN_VOTE_OPTIONS: u32 = 2;` / `pub const MAX_VOTE_OPTIONS: u32 = 8;`. MAX_PROPOSALS
// isn't a crate constant of its own -- proposal ids must be unique (see the caller's
// proposalIds.add check) within 1..MAX_PROPOSAL_ID, so a round can never have more than
// MAX_PROPOSAL_ID distinct proposals regardless; this mirrors that same bound for the
// round-size check rather than introducing an independent one.
private const val MAX_PROPOSALS = 50
private const val MIN_PROPOSAL_ID = 1
private const val MAX_PROPOSAL_ID = 50
private const val MIN_OPTIONS = 2
private const val MAX_OPTIONS = 8
private const val DEFAULT_MISSING_OPTION_INDEX = 0
