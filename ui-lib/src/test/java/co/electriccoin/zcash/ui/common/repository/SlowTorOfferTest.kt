package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.BlockHeight
import co.electriccoin.zcash.ui.common.model.SynchronizerError
import co.electriccoin.zcash.ui.common.repository.SlowTorPhase.ANSWERED
import co.electriccoin.zcash.ui.common.repository.SlowTorPhase.COUNTING
import co.electriccoin.zcash.ui.common.repository.SlowTorPhase.DUE
import co.electriccoin.zcash.ui.common.repository.SlowTorPhase.IDLE
import co.electriccoin.zcash.ui.common.repository.SlowTorPhase.OFFERED
import co.electriccoin.zcash.ui.common.repository.SlowTorReason.CONNECTING
import co.electriccoin.zcash.ui.common.repository.SlowTorReason.SYNCING
import co.electriccoin.zcash.ui.common.repository.SlowTorWork.Connecting
import co.electriccoin.zcash.ui.common.repository.SlowTorWork.None
import co.electriccoin.zcash.ui.common.repository.SlowTorWork.Syncing
import co.electriccoin.zcash.ui.common.repository.SlowTorWork.Waiting
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/** When a Tor over which the sync barely moves is offered to be turned off, and when that offer is over. */
class SlowTorOfferTest : WalletConnectionStatusTestBase() {
    private val clock = TestTimeSource()
    private var offer = SlowTorOffer()

    @Test
    fun nothingWaitsForTorWithoutAWalletWithoutTorOrOnceSynced() {
        assertEquals(None, slowTorWorkOf(null, isTorEnabled = true, TorCheckState.IDLE))
        assertEquals(None, slowTorWorkOf(reachedSyncing, isTorEnabled = false, TorCheckState.IDLE))
        assertEquals(None, slowTorWorkOf(reachedSyncing, isTorEnabled = true, TorCheckState.FAILING))
        assertEquals(None, slowTorWorkOf(reachedSynced, isTorEnabled = true, TorCheckState.IDLE))
        assertEquals(None, slowTorWorkOf(staleSynced, isTorEnabled = true, TorCheckState.IDLE))
    }

    @Test
    fun onlyAFailedWalletSetupEndsTheWaitForTor() {
        val chain = SynchronizerError.Chain(BlockHeight.new(2), BlockHeight.new(1))
        val others =
            listOf(
                SynchronizerError.Critical(null),
                SynchronizerError.Processor(null),
                SynchronizerError.Submission(null),
                chain
            )
        for ((snapshot, work) in listOf(staleSyncing to Connecting, reachedSyncing to Syncing(500))) {
            val failedSetup = snapshot.copy(synchronizerError = SynchronizerError.Setup(null))
            assertEquals(None, slowTorWorkOf(failedSetup, isTorEnabled = true, TorCheckState.IDLE))
            for (error in others) {
                val failed = snapshot.copy(synchronizerError = error)
                assertEquals(work, slowTorWorkOf(failed, isTorEnabled = true, TorCheckState.IDLE), "$error")
            }
        }
    }

    @Test
    fun aWalletWithoutAFreshChainTipIsConnecting() {
        for (status in Synchronizer.Status.entries - Synchronizer.Status.SYNCED) {
            val snapshot = snapshot(status, isChainTipFresh = false)
            assertEquals(Connecting, slowTorWorkOf(snapshot, isTorEnabled = true, TorCheckState.IDLE), "$status")
        }
    }

    @Test
    fun aWalletWithAFreshChainTipSyncsOrWaits() {
        for ((progress, permille) in listOf(0f to 0, 0.5f to 500, 0.1236f to 124, 1f to 1000)) {
            val snapshot = snapshot(Synchronizer.Status.SYNCING, isChainTipFresh = true, progress = progress)
            assertEquals(Syncing(permille), slowTorWorkOf(snapshot, isTorEnabled = true, TorCheckState.CHECKING))
        }
        for (status in Synchronizer.Status.entries - Synchronizer.Status.SYNCED - Synchronizer.Status.SYNCING) {
            val snapshot = snapshot(status, isChainTipFresh = true)
            assertEquals(Waiting, slowTorWorkOf(snapshot, isTorEnabled = true, TorCheckState.IDLE), "$status")
        }
    }

    @Test
    fun aMinuteOfConnectingIsDue() {
        change(conditions(Connecting))
        assertEquals(COUNTING, offer.phase)
        assertEquals(CONNECTING, offer.reason)

        assertDueAfter(60)
        assertTrue(offer.isReadyToShow)
        assertEquals(0, offer.gainedPermille)
    }

    @Test
    fun aSyncThatGainsLessThanHalfAPointIsDue() {
        change(syncing(100))
        pass(30)
        change(syncing(104))

        assertDueAfter(30)
        assertEquals(SYNCING, offer.reason)
        assertEquals(4, offer.gainedPermille)
    }

    @Test
    fun aSyncStuckAtEitherEndIsDue() {
        for (permille in listOf(0, 1000)) {
            offer = SlowTorOffer()
            change(syncing(permille))
            assertDueAfter(60)
        }
    }

    @Test
    fun halfAPointStartsTheCountAgainAlsoInSmallSteps() {
        change(syncing(100))
        pass(55)
        change(syncing(102))
        change(syncing(104))
        change(syncing(105))

        assertEquals(0, offer.gainedPermille)
        assertDueAfter(60)
    }

    @Test
    fun aDropStartsTheCountAgain() {
        change(syncing(100))
        pass(30)
        change(syncing(103))
        change(syncing(102))

        assertEquals(0, offer.gainedPermille)
        assertDueAfter(60)
    }

    @Test
    fun aChangedListStartsTheCountAgain() {
        for (work in listOf(Connecting, Syncing(100))) {
            offer = SlowTorOffer()
            change(conditions(work))
            pass(55)
            change(conditions(work, revision = 1))
            assertDueAfter(60)
        }
    }

    @Test
    fun theSameConditionsTwiceChangeNothing() {
        for (before in listOf(counting(30), due(), offered())) {
            offer = before
            change(conditions())
            assertEquals(before, offer)
        }
    }

    @Test
    fun aServerThatIsReachedGivesTheSyncAFullMinute() {
        change(conditions(Connecting))
        pass(55)
        change(syncing(100))

        assertEquals(SYNCING, offer.reason)
        assertDueAfter(60)
    }

    @Test
    fun aServerThatIsReachedAndLostAgainCountsNothingYet() {
        due(Connecting)
        change(conditions(Waiting))
        assertNull(offer.deadline)
        assertFalse(offer.isReadyToShow)
        pass(120)

        change(syncing(100))
        assertDueAfter(60)
    }

    @Test
    fun connectingAfterASyncGetsItsOwnMinute() {
        change(syncing(100))
        pass(55)
        change(conditions(Connecting))

        assertEquals(CONNECTING, offer.reason)
        assertDueAfter(60)
    }

    @Test
    fun aSyncThatWaitsForItsServerKeepsTheCount() {
        change(syncing(100))
        pass(30)
        change(conditions(Waiting))
        assertNull(offer.deadline)
        pass(120)
        assertEquals(COUNTING, offer.phase)

        change(syncing(101))
        assertEquals(1, offer.gainedPermille)
        assertDueAfter(30)
    }

    @Test
    fun anOutageOfThePrivateConnectionPausesASync() {
        change(syncing(100))
        pass(30)
        change(conditions(isDown = true))
        assertNull(offer.deadline)
        pass(120)

        change(conditions())
        assertDueAfter(30)
    }

    @Test
    fun anOutageOfThePrivateConnectionDoesNotStopConnectingButHoldsItsOfferBack() {
        change(conditions(Connecting))
        pass(20)
        change(conditions(Connecting, isDown = true))
        assertDueAfter(40)
        assertFalse(offer.isReadyToShow)
        offer = offer.presented()
        assertEquals(DUE, offer.phase)

        change(conditions(Connecting))
        assertEquals(DUE, offer.phase)
        assertTrue(offer.isReadyToShow)
    }

    @Test
    fun aRestartDuringAPauseCountsOnlyAfterIt() {
        change(syncing(100))
        pass(55)
        change(conditions(isDown = true, revision = 1))
        assertNull(offer.deadline)
        pass(120)

        change(conditions(revision = 1))
        assertDueAfter(60)
    }

    @Test
    fun waitingAloneStartsNothing() {
        change(conditions(Waiting))
        assertEquals(IDLE, offer.phase)
        assertNull(offer.deadline)
    }

    @Test
    fun aCountThatEndsIsForgotten() {
        for (end in ENDS) {
            for (before in listOf(counting(55), due())) {
                offer = before
                change(end)
                assertEquals(SlowTorOffer(end), offer)

                change(conditions())
                assertDueAfter(60)
            }
        }
    }

    @Test
    fun aDueOfferIsDroppedWhenTheSyncMovesOn() {
        for (moved in listOf(syncing(105), syncing(99), conditions(revision = 1))) {
            due()
            change(moved)
            assertEquals(COUNTING, offer.phase)
            assertFalse(offer.isReadyToShow)
            assertDueAfter(60)
        }
    }

    @Test
    fun aDueOfferWaitsWhileItIsPaused() {
        for (pause in listOf(conditions(Waiting), conditions(isDown = true))) {
            due()
            change(pause)
            pass(600)
            assertFalse(offer.isReadyToShow)
            assertEquals(DUE, offer.presented().phase)

            change(conditions())
            assertTrue(offer.isReadyToShow)
        }
    }

    @Test
    fun onlyADueOfferCanBePresented() {
        for (before in listOf(SlowTorOffer(), counting(55))) {
            assertEquals(before, before.presented())
        }
        assertEquals(OFFERED, due().presented().phase)
    }

    @Test
    fun anOpenOfferStaysThroughProgressPausesAndNoNetwork() {
        offered()
        val changes =
            listOf(
                syncing(104),
                syncing(500),
                syncing(10),
                conditions(Waiting),
                conditions(Connecting),
                conditions(isDown = true),
                conditions(revision = 1),
                conditions(isOnline = false),
            )
        for (change in changes) {
            change(change)
            assertEquals(OFFERED, offer.phase, "$change")
            assertFalse(offer.isReadyToShow)
            assertEquals(SYNCING, offer.reason)
        }
    }

    @Test
    fun anOpenOfferEndsWithNothingToWaitForOrInTheBackground() {
        for (work in listOf(Connecting, Syncing(100))) {
            for (end in listOf(conditions(None), conditions(work, isInForeground = false))) {
                offered(work)
                change(end)
                assertEquals(SlowTorOffer(end), offer)
            }
        }
    }

    @Test
    fun anOpenOfferAboutConnectingEndsOnceAServerIsReached() {
        offered(Connecting)
        change(conditions(Waiting))
        assertEquals(IDLE, offer.phase)

        offered(Connecting)
        change(conditions(Connecting, isOnline = false))
        assertEquals(OFFERED, offer.phase)
        change(syncing(100))
        assertEquals(COUNTING, offer.phase)
        assertDueAfter(60)
    }

    @Test
    fun aClosedOfferCountsAnewFromWhatThereIsNow() {
        offered()
        change(syncing(300))
        offer = offer.closed(clock.markNow())
        assertDueAfter(60)

        offered()
        change(conditions(isOnline = false))
        assertEquals(IDLE, offer.closed(clock.markNow()).phase)
    }

    @Test
    fun closingWithoutAnOfferChangesNothing() {
        for (before in listOf(SlowTorOffer(), counting(30), due())) {
            assertEquals(before, before.closed(clock.markNow()))
        }
    }

    /** The sheet can be open for a Tor that fails, while there is no slow offer or even no count. */
    @Test
    fun anAnswerCountsInEveryPhase() {
        for (before in listOf(SlowTorOffer(), counting(30), due(), offered())) {
            offer = before.answered()
            assertEquals(ANSWERED, offer.phase)
            assertNull(offer.deadline)
            change(conditions())
            pass(120)
            assertEquals(ANSWERED, offer.phase)
            assertFalse(offer.isReadyToShow)
        }
    }

    @Test
    fun anAnswerIsFinalAndRecordsTheConditions() {
        offer = offered().answered()
        val changes = listOf(conditions(None), conditions(Connecting), syncing(500), conditions(isInForeground = false))
        for (change in changes) {
            change(change)
            pass(120)
            assertEquals(ANSWERED, offer.phase)
            assertEquals(change, offer.conditions)
            assertEquals(offer, offer.presented())
            assertEquals(offer, offer.closed(clock.markNow()))
        }
    }

    @Test
    fun aNewSessionCountsFromTheCurrentConditionsInEveryPhase() {
        for (before in listOf(counting(55), due(), offered(), offered().answered())) {
            offer = before
            change(syncing(103))
            offer = offer.newSession(clock.markNow())
            assertEquals(0, offer.gainedPermille)
            assertDueAfter(60)
        }
        assertEquals(IDLE, SlowTorOffer().newSession(clock.markNow()).phase)
    }

    @Test
    fun aWalletThatIsGoneOrTorTurnedOffResetsEverything() {
        val gone = SlowTorConditions(isOnline = true, isInForeground = true)
        for (before in listOf(counting(55), due(), offered(), offered().answered())) {
            offer = before
            change(gone)
            assertEquals(SlowTorOffer(gone), offer)
        }
    }

    @Test
    fun transactionsAreFollowedOnlyWhileTheyMatter() {
        assertFalse(SlowTorOffer().isFollowingTransactions)
        assertTrue(counting(0).isFollowingTransactions)
        assertTrue(offered().isFollowingTransactions)
        assertFalse(offered().answered().isFollowingTransactions)

        for (before in listOf(SlowTorOffer(), counting(30), due(), offered())) {
            offer = before
            change(conditions(isInForeground = false))
            assertFalse(offer.isFollowingTransactions)
            change(conditions())
            assertTrue(offer.isFollowingTransactions)
        }
    }

    private fun conditions(
        work: SlowTorWork = Syncing(100),
        isOnline: Boolean = true,
        isInForeground: Boolean = true,
        isDown: Boolean = false,
        revision: Int = 0,
    ) = SlowTorConditions(
        isTorInUse = true,
        work = work,
        isOnline = isOnline,
        isInForeground = isInForeground,
        isPrivateConnectionDown = isDown,
        transactionsRevision = revision,
    )

    private fun syncing(permille: Int) = conditions(Syncing(permille))

    private fun change(conditions: SlowTorConditions) {
        offer = offer.follow(conditions, clock.markNow())
    }

    private fun pass(seconds: Int) {
        clock += seconds.seconds
        offer = offer.timePassed(clock.markNow())
    }

    private fun assertDueAfter(seconds: Int) {
        assertNotNull(offer.deadline)
        pass(seconds - 1)
        assertEquals(COUNTING, offer.phase)
        pass(1)
        assertEquals(DUE, offer.phase)
        assertNull(offer.deadline)
    }

    private fun counting(
        seconds: Int,
        work: SlowTorWork = Syncing(100)
    ): SlowTorOffer {
        offer = SlowTorOffer()
        change(conditions(work))
        pass(seconds)
        return offer
    }

    private fun due(work: SlowTorWork = Syncing(100)): SlowTorOffer {
        counting(60, work)
        assertEquals(DUE, offer.phase)
        return offer
    }

    private fun offered(work: SlowTorWork = Syncing(100)): SlowTorOffer {
        offer = due(work).presented()
        assertEquals(OFFERED, offer.phase)
        return offer
    }

    private companion object {
        val ENDS =
            listOf(
                SlowTorConditions(isTorInUse = true, work = None, isOnline = true, isInForeground = true),
                SlowTorConditions(isTorInUse = true, work = Syncing(100), isOnline = false, isInForeground = true),
                SlowTorConditions(isTorInUse = true, work = Syncing(100), isOnline = true, isInForeground = false),
            )
    }
}
