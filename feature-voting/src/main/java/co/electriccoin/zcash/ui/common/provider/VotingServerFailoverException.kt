package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.zcash.ui.common.model.voting.VotingConfigException
import io.ktor.client.plugins.ResponseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

internal class VotingServerFailoverException(
    val path: String,
    val serverUrls: List<String>,
    val lastError: Throwable?
) : IllegalStateException(
        "All configured vote servers failed for $path",
        lastError
    )

/**
 * The OHTTP gateway does not carry this predefined vote server (its host list, which the SDK keeps, does not
 * name it), so the SDK refused the request before anything was sent. The server is not broken and nothing went
 * out another way (never direct, never over Tor): another server of the voting service may be carried, so the
 * failover walk moves on to the next one. The message names no host.
 */
internal class UnsupportedVoteServerException(
    cause: Throwable? = null
) : IllegalStateException("The OHTTP gateway does not carry this vote server", cause)

internal suspend fun <T> withVoteServerFailover(
    path: String,
    serverUrls: List<String>,
    shouldTryNext: (Throwable) -> Boolean = ::shouldTryNextVoteServer,
    operation: suspend (String) -> T
): T {
    val normalizedServerUrls = serverUrls.normalizedVoteServerUrls()
    if (normalizedServerUrls.isEmpty()) {
        throw VotingServerFailoverException(
            path = path,
            serverUrls = emptyList(),
            lastError = null
        )
    }

    var lastError: Throwable? = null
    // A refusal only counts while no real error was seen, so it never hides one: when every server fails, the
    // last real error is thrown, as before servers could be refused, and a refusal only when every server was.
    var hasRealError = false
    for (serverUrl in normalizedServerUrls) {
        try {
            return operation(serverUrl)
        } catch (exception: TimeoutCancellationException) {
            // MOB-1811: a per-server attempt is now bounded by the caller wrapping [operation]
            // in withTorRequestTimeoutFallback (VotingApiProvider.kt) to stop a vote server
            // that's dropping - not refusing - Tor connections from hanging this whole failover
            // walk. TimeoutCancellationException EXTENDS CancellationException, so it MUST be
            // caught here, before the plain CancellationException clause below, or a deliberate
            // per-attempt timeout would be misread as genuine outer cancellation and abort the
            // walk instead of falling through to the next server.
            lastError = exception
            hasRealError = true
            if (!shouldTryNext(exception)) {
                throw exception
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: UnsupportedVoteServerException) {
            if (!hasRealError) {
                lastError = exception
            }
            if (!shouldTryNext(exception)) {
                throw exception
            }
        } catch (exception: Exception) {
            lastError = exception
            hasRealError = true
            if (!shouldTryNext(exception)) {
                throw exception
            }
        }
    }

    throw VotingServerFailoverException(
        path = path,
        serverUrls = normalizedServerUrls,
        lastError = lastError
    )
}

internal fun shouldTryNextVoteServer(throwable: Throwable): Boolean =
    shouldTryNextVoteServer(throwable, retryOnTimeout = false)

/**
 * Safe for idempotent GETs (fetchAllRounds, fetchTallyResults, commitment-tree reads, ...): a
 * timeout can't have caused a server-side side effect there, so failing over to the next mirror
 * is always the right call — unlike [shouldTryNextVoteServer]'s default, which exists specifically
 * to stop that same failover for non-idempotent POSTs (delegate/cast vote).
 */
internal fun shouldTryNextVoteServerForRead(throwable: Throwable): Boolean =
    shouldTryNextVoteServer(throwable, retryOnTimeout = true)

/**
 * A [TimeoutCancellationException] means the request may have timed out after delivery.
 * For POSTs (delegate/cast vote), retrying on another server risks a double submission, so the default
 * ([retryOnTimeout] = false) surfaces the timeout instead of failing over; idempotent GET call sites opt
 * back in through [shouldTryNextVoteServerForRead]. The timeout branch must precede
 * [CancellationException], which it extends.
 */
private fun shouldTryNextVoteServer(
    throwable: Throwable,
    retryOnTimeout: Boolean
): Boolean =
    // A server the gateway does not carry is not broken: another one may be carried, so it is tried next.
    when (throwable) {
        is TimeoutCancellationException -> retryOnTimeout
        is CancellationException -> false
        is UnsupportedVoteServerException -> true
        is VotingConfigException -> false
        is ResponseException -> throwable.response.status.value >= HTTP_BAD_REQUEST
        else -> true
    }

internal fun List<String>.normalizedVoteServerUrls(): List<String> =
    map(String::trim)
        .filter(String::isNotEmpty)
        .map { serverUrl -> serverUrl.trimEnd('/') }
        .distinct()

private const val HTTP_BAD_REQUEST = 400
