package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.repository.ConnectionProblem
import co.electriccoin.zcash.ui.common.repository.HomeMessageData
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * [disconnectedMessageFor] (MOB-3042): the SDK's DISCONNECTED covers an offline phone and a server that doesn't answer,
 * so the phone's own connection decides which one the banner names.
 */
class DisconnectedMessageTest {
    @Test
    fun noBannerBeforeEitherGraceRunsOut() {
        listOf(true, false).forEach { isOnline ->
            assertNull(
                disconnectedMessageFor(
                    isDisconnectedSustained = false,
                    isOfflineSustained = false,
                    isSdkMakingProgress = false,
                    isOnline = isOnline
                )
            )
        }
    }

    @Test
    fun anOnlinePhoneThatCanNotReachTheServerGetsCanNotReachTheServer() {
        assertEquals(
            HomeMessageData.Disconnected(ConnectionProblem.SERVER_UNREACHABLE),
            disconnectedMessageFor(
                isDisconnectedSustained = true,
                isOfflineSustained = false,
                isSdkMakingProgress = false,
                isOnline = true
            )
        )
    }

    /** Replaces `anOfflinePhoneGetsOfflineEvenBeforeTheSdkReportsDisconnected`: offline alone no longer shows. */
    @Test
    fun anOfflinePhoneWithASyncingOrSyncedSdkShowsNoBanner() {
        assertNull(
            disconnectedMessageFor(
                isDisconnectedSustained = false,
                isOfflineSustained = true,
                isSdkMakingProgress = true,
                isOnline = false
            )
        )
    }

    @Test
    fun anOfflinePhoneThatTheSdkCanNotWorkAroundGetsOffline() {
        assertEquals(
            HomeMessageData.Disconnected(ConnectionProblem.OFFLINE),
            disconnectedMessageFor(
                isDisconnectedSustained = false,
                isOfflineSustained = true,
                isSdkMakingProgress = false,
                isOnline = false
            )
        )
    }

    @Test
    fun aSustainedSdkDisconnectWithAnOfflinePhoneGetsOffline() {
        assertEquals(
            HomeMessageData.Disconnected(ConnectionProblem.OFFLINE),
            disconnectedMessageFor(
                isDisconnectedSustained = true,
                isOfflineSustained = true,
                isSdkMakingProgress = false,
                isOnline = false
            )
        )
    }

    @Test
    fun aPhoneThatJustWentOfflineDuringAnOutageReadsOffline() {
        assertEquals(
            HomeMessageData.Disconnected(ConnectionProblem.OFFLINE),
            disconnectedMessageFor(
                isDisconnectedSustained = true,
                isOfflineSustained = false,
                isSdkMakingProgress = false,
                isOnline = false
            )
        )
    }
}
