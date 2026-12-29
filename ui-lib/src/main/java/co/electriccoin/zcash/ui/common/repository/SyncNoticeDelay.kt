package co.electriccoin.zcash.ui.common.repository

import kotlin.time.Duration.Companion.seconds

/**
 * How long a sync must keep running before the app talks about it (MOB-2338): the sync message on Home
 * ([walletConnectionStatusFlow]) and the balances sheet's "You can shield once your wallet finishes syncing." The SDK
 * refuses to shield while the wallet is behind the chain tip, so Shield is disabled for the whole sync, but a quick
 * catch-up after a new block should not flash either.
 *
 * Product asked for 3-5 s. 4 s is the middle of that range and the value iOS uses (`SyncNoticeTiming.delay`), so both
 * apps speak up at the same moment.
 */
internal val SYNC_NOTICE_DELAY = 4.seconds
