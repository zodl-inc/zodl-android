package co.electriccoin.zcash.ui.common.repository

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * [isHeldFor] on the wallet syncing flag: the shield notice waits for a sync that keeps going (MOB-3042), so a quick
 * catch-up never flashes it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncNoticeDelayTest {
    @Test
    fun `the delay is in product's 3 to 5 second range`() {
        assert(SYNC_NOTICE_DELAY in 3.seconds..5.seconds)
    }

    @Test
    fun `a sync shorter than the delay never counts`() =
        runTest {
            val isSyncing = MutableStateFlow(false)
            val seen = mutableListOf<Boolean>()
            val job = isSyncing.isHeldFor(SYNC_NOTICE_DELAY).onEach { seen += it }.launchIn(this)
            runCurrent()

            isSyncing.value = true
            advanceTimeBy(SYNC_NOTICE_DELAY - 1.milliseconds)
            isSyncing.value = false
            advanceTimeBy(SYNC_NOTICE_DELAY * 2)

            assertEquals(listOf(false), seen)
            job.cancel()
        }

    @Test
    fun `a sync that lasts the delay counts and clears as soon as it ends`() =
        runTest {
            val isSyncing = MutableStateFlow(false)
            val seen = mutableListOf<Boolean>()
            val job = isSyncing.isHeldFor(SYNC_NOTICE_DELAY).onEach { seen += it }.launchIn(this)
            runCurrent()

            isSyncing.value = true
            advanceTimeBy(SYNC_NOTICE_DELAY)
            runCurrent()
            assertEquals(listOf(false, true), seen)

            isSyncing.value = false
            runCurrent()
            assertEquals(listOf(false, true, false), seen)
            job.cancel()
        }

    @Test
    fun `a break in the sync starts the delay again`() =
        runTest {
            val isSyncing = MutableStateFlow(true)
            val seen = mutableListOf<Boolean>()
            val job = isSyncing.isHeldFor(SYNC_NOTICE_DELAY).onEach { seen += it }.launchIn(this)
            runCurrent()

            advanceTimeBy(SYNC_NOTICE_DELAY - 1.seconds)
            isSyncing.value = false
            runCurrent()
            isSyncing.value = true
            advanceTimeBy(SYNC_NOTICE_DELAY - 1.seconds)
            assertEquals(listOf(false), seen)

            advanceTimeBy(1.seconds)
            runCurrent()
            assertEquals(listOf(false, true), seen)
            job.cancel()
        }
}
