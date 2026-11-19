package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.zcash.ui.common.model.voting.StaticVotingConfig
import co.electriccoin.zcash.ui.common.model.voting.VotingConfigException
import co.electriccoin.zcash.ui.common.model.voting.toLowerHex
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class VoteServerFailoverTest {
    @Test
    fun timeoutCancellationDuringAttemptFallsThroughToNextServerInsteadOfAborting() =
        runBlocking {
            // MOB-1811: a per-server attempt bounded by withTorRequestTimeoutFallback throws
            // TimeoutCancellationException (a CancellationException subtype) on expiry. Before
            // the fix, withVoteServerFailover's catch (exception is CancellationException) branch
            // misread that as genuine outer cancellation and aborted the whole walk instead of
            // trying the second server.
            val triedServers = mutableListOf<String>()

            val result =
                withVoteServerFailover(
                    path = "/shielded-vote/v1/rounds",
                    serverUrls = listOf("https://first.example.com", "https://second.example.com"),
                    // The default predicate never fails over on timeout (a POST may have been delivered);
                    // idempotent reads opt back in, which is where the per-attempt Tor timeout matters.
                    shouldTryNext = ::shouldTryNextVoteServerForRead
                ) { serverUrl ->
                    triedServers += serverUrl
                    if (serverUrl == "https://first.example.com") {
                        withTimeout(10L) { delay(1_000L) }
                    }
                    "rounds"
                }

            assertEquals("rounds", result)
            assertEquals(
                listOf("https://first.example.com", "https://second.example.com"),
                triedServers
            )
        }

    @Test
    fun genuineCancellationDuringAttemptStillPropagatesInsteadOfTryingNextServer() {
        val triedServers = mutableListOf<String>()

        assertFailsWith<CancellationException> {
            runBlocking {
                withVoteServerFailover(
                    path = "/shielded-vote/v1/rounds",
                    serverUrls = listOf("https://first.example.com", "https://second.example.com")
                ) { serverUrl ->
                    triedServers += serverUrl
                    throw CancellationException("outer job cancelled")
                }
            }
        }

        assertEquals(listOf("https://first.example.com"), triedServers)
    }

    @Test
    fun firstVoteServerFailureFallsThroughToSecondServer() =
        runBlocking {
            val triedServers = mutableListOf<String>()

            val result =
                withVoteServerFailover(
                    path = "/shielded-vote/v1/rounds",
                    serverUrls = listOf(" https://first.example.com/ ", "https://second.example.com")
                ) { serverUrl ->
                    triedServers += serverUrl
                    if (serverUrl == "https://first.example.com") {
                        error("first server unavailable")
                    }
                    "rounds"
                }

            assertEquals("rounds", result)
            assertEquals(
                listOf("https://first.example.com", "https://second.example.com"),
                triedServers
            )
        }

    @Test
    fun allVoteServersFailedReturnsStableTypedError() {
        val exception =
            assertFailsWith<VotingServerFailoverException> {
                runBlocking {
                    withVoteServerFailover(
                        path = "/shielded-vote/v1/tally-results/abc",
                        serverUrls = listOf("https://first.example.com", "https://second.example.com")
                    ) {
                        error("server unavailable")
                    }
                }
            }

        assertEquals("/shielded-vote/v1/tally-results/abc", exception.path)
        assertEquals(
            listOf("https://first.example.com", "https://second.example.com"),
            exception.serverUrls
        )
        assertEquals("server unavailable", exception.lastError?.message)
    }

    @Test
    fun nonRetryableConfigFailureDoesNotTryNextServer() {
        val triedServers = mutableListOf<String>()
        val expected = VotingConfigException("round authentication failed")

        val exception =
            assertFailsWith<VotingConfigException> {
                runBlocking {
                    withVoteServerFailover(
                        path = "/shielded-vote/v1/rounds/active",
                        serverUrls = listOf("https://first.example.com", "https://second.example.com")
                    ) { serverUrl ->
                        triedServers += serverUrl
                        throw expected
                    }
                }
            }

        assertSame(expected, exception)
        assertEquals(listOf("https://first.example.com"), triedServers)
    }

    @Test
    fun endorsedRoundsTreatsBadRequestAndNotFoundAsEmpty() {
        assertTrue(shouldTreatEndorsedRoundsStatusAsEmpty(HttpStatusCode.BadRequest))
        assertTrue(shouldTreatEndorsedRoundsStatusAsEmpty(HttpStatusCode.NotFound))
        assertFalse(shouldTreatEndorsedRoundsStatusAsEmpty(HttpStatusCode.InternalServerError))
    }

    @Test
    fun exhaustedEndorsedRoundsFailoverTreatsOnlyBadRequestAndNotFoundAsEmpty() {
        assertTrue(
            shouldTreatEndorsedRoundsFailoverFailuresAsEmpty(
                listOf(HttpStatusCode.BadRequest, HttpStatusCode.NotFound)
            )
        )
        assertFalse(shouldTreatEndorsedRoundsFailoverFailuresAsEmpty(emptyList()))
        assertFalse(
            shouldTreatEndorsedRoundsFailoverFailuresAsEmpty(
                listOf(HttpStatusCode.NotFound, HttpStatusCode.InternalServerError)
            )
        )
        assertFalse(
            shouldTreatEndorsedRoundsFailoverFailuresAsEmpty(
                listOf(HttpStatusCode.NotFound, null)
            )
        )
    }

    @Test
    fun invalidConfiguredSourceFallsBackToBundledPinnedSources() {
        val sources = resolvePinnedConfigSource("not a url")

        assertEquals(StaticVotingConfig.BUNDLED_PINNED_CONFIG_SOURCES, sources)
    }

    @Test
    fun emptyConfiguredSourceFallsBackToBundledPinnedSources() {
        val sources = resolvePinnedConfigSource("")

        assertEquals(StaticVotingConfig.BUNDLED_PINNED_CONFIG_SOURCES, sources)
    }

    @Test
    fun anUnsupportedVoteServerMovesOnToTheNextServer() =
        runBlocking {
            val tried = mutableListOf<String>()

            val result =
                withVoteServerFailover(
                    path = "/shielded-vote/v1/rounds",
                    serverUrls = listOf("https://first.example.com", "https://second.example.com"),
                    shouldTryNext = ::shouldTryNextVoteServerForRead
                ) { serverUrl ->
                    tried += serverUrl
                    if (serverUrl == "https://first.example.com") throw UnsupportedVoteServerException()
                    "rounds"
                }

            assertEquals("rounds", result)
            assertEquals(listOf("https://first.example.com", "https://second.example.com"), tried)
        }

    @Test
    fun aRefusalIsNotATerminalErrorEvenForPosts() {
        assertTrue(shouldTryNextVoteServer(UnsupportedVoteServerException()))
        assertTrue(shouldTryNextVoteServerForRead(UnsupportedVoteServerException()))
    }

    @Test
    fun theWalkEndsWithTheRefusalWhenEveryServerWasRefused() {
        val failure =
            assertFailsWith<VotingServerFailoverException> {
                runBlocking {
                    withVoteServerFailover<String>(
                        path = "/shielded-vote/v1/rounds",
                        serverUrls = listOf("https://first.example.com", "https://second.example.com"),
                        shouldTryNext = ::shouldTryNextVoteServerForRead
                    ) { throw UnsupportedVoteServerException() }
                }
            }

        assertTrue(failure.lastError is UnsupportedVoteServerException)
    }

    @Test
    fun aRefusalNeverHidesARealError() {
        val timeout = java.io.IOException("connection reset")
        val failure =
            assertFailsWith<VotingServerFailoverException> {
                runBlocking {
                    withVoteServerFailover<String>(
                        path = "/shielded-vote/v1/rounds",
                        serverUrls =
                            listOf(
                                "https://first.example.com",
                                "https://second.example.com",
                                "https://third.example.com"
                            ),
                        shouldTryNext = ::shouldTryNextVoteServerForRead
                    ) { serverUrl ->
                        // A real error first, then refusals: the real one is what the walk reports.
                        if (serverUrl == "https://first.example.com") throw timeout
                        throw UnsupportedVoteServerException()
                    }
                }
            }

        assertSame(timeout, failure.lastError)
    }

    @Test
    fun aRealErrorAfterARefusalBecomesTheLastError() {
        val reset = java.io.IOException("connection reset")
        val failure =
            assertFailsWith<VotingServerFailoverException> {
                runBlocking {
                    withVoteServerFailover<String>(
                        path = "/shielded-vote/v1/rounds",
                        serverUrls = listOf("https://first.example.com", "https://second.example.com"),
                        shouldTryNext = ::shouldTryNextVoteServerForRead
                    ) { serverUrl ->
                        if (serverUrl == "https://first.example.com") throw UnsupportedVoteServerException()
                        throw reset
                    }
                }
            }

        assertSame(reset, failure.lastError)
    }

    @Test
    fun validConfiguredSourceCanBeUnpinned() {
        val sources = resolvePinnedConfigSource("https://override.example.com/static-voting-config.json?foo=bar")

        assertEquals(1, sources.size)
        assertEquals("https://override.example.com/static-voting-config.json?foo=bar", sources.single().url)
        assertEquals(null, sources.single().sha256)
    }

    @Test
    fun bundledMirrorEqualOverrideResolvesToFullBundledWalk() {
        val sources = resolvePinnedConfigSource(StaticVotingConfig.BUNDLED_PINNED_SOURCE_MIRROR)

        assertEquals(StaticVotingConfig.BUNDLED_PINNED_CONFIG_SOURCES, sources)
    }

    @Test
    fun bundledUrlWithDifferentChecksumStaysSingleSource() {
        val differentChecksum = "0a".repeat(32)
        val overrideUrl =
            StaticVotingConfig.BUNDLED_PINNED_SOURCE.substringBefore("checksum=") + "checksum=sha256:$differentChecksum"

        val sources = resolvePinnedConfigSource(overrideUrl)

        assertEquals(1, sources.size)
        assertEquals(differentChecksum, sources.single().sha256?.toLowerHex())
    }
}
