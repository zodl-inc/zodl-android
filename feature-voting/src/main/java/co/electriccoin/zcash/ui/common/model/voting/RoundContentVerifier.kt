package co.electriccoin.zcash.ui.common.model.voting

import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

/**
 * Checks that the ballot content a vote server returned belongs to the round id the wallet
 * authenticated (GHSA-jf66).
 *
 * The signed dynamic config pins a `vote_round_id`, but a server answers with the round's
 * proposals, option labels and `proposals_hash` in the same response. Comparing the labels to
 * that `proposals_hash` alone proves nothing, because a malicious server controls both. The
 * only value the server cannot choose is the round id, so the wallet recomputes it:
 *
 *  1. `proposals_hash` = SHA-256 of the proposals serialized exactly like the publisher's
 *     JavaScript `JSON.stringify` (see [proposalsHash]).
 *  2. `vote_round_id` = the chain's Poseidon derivation over that hash and the other round
 *     fields (see [deriveRoundId]).
 *
 * Either mismatch means the displayed labels are not the ones the round id commits to.
 */
object RoundContentVerifier {
    /** Derives a round id from the round fields. Implemented by the SDK's `deriveRoundId`. */
    fun interface RoundIdDeriver {
        suspend fun derive(
            createdAtHeight: Long,
            snapshotBlockhash: ByteArray,
            proposalsHash: ByteArray,
            voteEndTime: Long,
            nullifierImtRoot: ByteArray,
            ncRoot: ByteArray
        ): ByteArray
    }

    /** Which check a round failed, so a log can tell a tampered response from a non-standard publisher. */
    enum class Result {
        CONSISTENT,

        /** The proposals do not hash to the `proposals_hash` the server sent. */
        PROPOSALS_HASH_MISMATCH,

        /** The recomputed round id is not the authenticated one, or it cannot be derived. */
        ROUND_ID_MISMATCH
    }

    /** Checks the session's proposals and round id against each other. */
    suspend fun check(session: VotingSession, deriver: RoundIdDeriver): Result {
        val expectedProposalsHash = proposalsHash(session.proposals)
        if (!MessageDigest.isEqual(expectedProposalsHash, session.proposalsHash)) {
            return Result.PROPOSALS_HASH_MISMATCH
        }

        val derivedRoundId =
            try {
                deriver.derive(
                    createdAtHeight = session.createdAtHeight,
                    snapshotBlockhash = session.snapshotBlockhash,
                    proposalsHash = expectedProposalsHash,
                    voteEndTime = session.voteEndTime.epochSecond,
                    nullifierImtRoot = session.nullifierIMTRoot,
                    ncRoot = session.ncRoot
                )
            } catch (
                @Suppress("RethrowCaughtException") e: CancellationException
            ) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: RuntimeException
            ) {
                // The native layer rejects malformed input, such as a root that is not a canonical
                // field element. A round that cannot be derived cannot be authenticated.
                return Result.ROUND_ID_MISMATCH
            }
        return if (MessageDigest.isEqual(derivedRoundId, session.voteRoundId)) {
            Result.CONSISTENT
        } else {
            Result.ROUND_ID_MISMATCH
        }
    }

    /**
     * SHA-256 over `[{id,title,description,options:[{index,label[,description]}]}]` written the way
     * JavaScript's `JSON.stringify` writes it: no whitespace, keys in this order, an option's
     * `description` left out when empty. `zip_number` and `forum_url` are not part of the hash.
     */
    fun proposalsHash(proposals: List<Proposal>): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(canonicalProposalsJson(proposals).toByteArray(Charsets.UTF_8))

    internal fun canonicalProposalsJson(proposals: List<Proposal>): String =
        buildString {
            append('[')
            proposals.forEachIndexed { proposalIndex, proposal ->
                if (proposalIndex > 0) append(',')
                append("{\"id\":").append(proposal.id)
                append(",\"title\":").appendJsonString(proposal.title)
                append(",\"description\":").appendJsonString(proposal.description)
                append(",\"options\":[")
                proposal.options.forEachIndexed { optionIndex, option ->
                    if (optionIndex > 0) append(',')
                    append("{\"index\":").append(option.id)
                    append(",\"label\":").appendJsonString(option.label)
                    if (!option.description.isNullOrEmpty()) {
                        append(",\"description\":").appendJsonString(option.description)
                    }
                    append('}')
                }
                append("]}")
            }
            append(']')
        }
}

private const val FIRST_PRINTABLE_CHAR = 0x20

/** Mirrors the escaping of JavaScript's well-formed `JSON.stringify` for strings. */
private fun StringBuilder.appendJsonString(value: String): StringBuilder {
    append('"')
    for ((index, char) in value.withIndex()) {
        when {
            char == '"' -> {
                append("\\\"")
            }

            char == '\\' -> {
                append("\\\\")
            }

            char == '\b' -> {
                append("\\b")
            }

            char == '\u000C' -> {
                append("\\f")
            }

            char == '\n' -> {
                append("\\n")
            }

            char == '\r' -> {
                append("\\r")
            }

            char == '\t' -> {
                append("\\t")
            }

            char.code < FIRST_PRINTABLE_CHAR || char.isLoneSurrogate(value, index) -> {
                append("\\u").append(char.code.toString(HEX_RADIX).padStart(HEX_DIGITS, '0'))
            }

            else -> {
                append(char)
            }
        }
    }
    return append('"')
}

private fun Char.isLoneSurrogate(value: String, index: Int): Boolean =
    when {
        isHighSurrogate() -> index + 1 >= value.length || !value[index + 1].isLowSurrogate()
        isLowSurrogate() -> index == 0 || !value[index - 1].isHighSurrogate()
        else -> false
    }

private const val HEX_RADIX = 16
private const val HEX_DIGITS = 4
