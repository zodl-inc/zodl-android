package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.Synchronizer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * How long a [Synchronizer.Status.DISCONNECTED] status must last before the automatic server selection
 * ([AutomaticServerRepository]) treats it as a connectivity edge, so one failed call or a status blip around a
 * lifecycle change does not probe the gateway. Server selection only: what Home says about the connection has its own
 * timings ([walletConnectionStatusFlow]).
 *
 * The timer is uninterrupted on purpose, which relies on the SDK reporting a sustained outage as a
 * steady DISCONNECTED: the slipstream engine retrying a failed initial pass alternates state 1 (an
 * attempt) and idle (a backoff of 3, 6, 12, 24, 30 s) and the SDK keeps the status DISCONNECTED across
 * those attempts until a snapshot shows the server was reached (`nextStatus`/`serverReached` in
 * `slipstream-lib`), so the flapping never resets this grace; a failed engine restart reads as
 * DISCONNECTED too (`hostWantsRunning`). Were the SDK to flap, an outage shorter than the next idle gap
 * would never be acted on - keep the two in step.
 */
internal val DISCONNECTED_GRACE = 20.seconds

/**
 * Whether the status has been [Synchronizer.Status.DISCONNECTED] for at least [grace] without
 * interruption. Emits `false` at once for any status (so a consumer combining it never waits), `true`
 * [grace] after the status became DISCONNECTED and stayed so, and `false` again as soon as it is
 * anything else; equal values are not repeated, so a sustained outage reads as one `false -> true` edge.
 */
internal fun Flow<Synchronizer.Status>.isDisconnectedFor(grace: Duration = DISCONNECTED_GRACE): Flow<Boolean> =
    map { it == Synchronizer.Status.DISCONNECTED }.isHeldFor(grace)

/**
 * Whether the condition has been `true` for at least [duration] without interruption, with the same contract as
 * [isDisconnectedFor]: `false` at once, `true` [duration] after the condition became `true` and stayed so, `false`
 * again as soon as it is `false`, and no repeated values.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<Boolean>.isHeldFor(duration: Duration): Flow<Boolean> =
    distinctUntilChanged()
        .transformLatest { held ->
            emit(false)
            if (held) {
                delay(duration)
                emit(true)
            }
        }.distinctUntilChanged()

/**
 * How long after the network comes back a server that is not reached still reads as "Reconnecting…" and not as
 * [ConnectionProblem.SERVER_UNREACHABLE]: the sync engine retries with a backoff of up to 30 s, so it needs this long
 * to reconnect by itself before the server is worth blaming. It covers every loss of the server that begins within it,
 * as the synchronizer can report the outage late.
 */
internal val RECONNECT_GRACE = 35.seconds

/**
 * [RECONNECT_GRACE] while Tor is on: Tor bootstraps its circuits again after the outage, which takes up to 60 s on
 * top of the engine's retry backoff.
 */
internal val RECONNECT_GRACE_WITH_TOR = 75.seconds

internal fun reconnectGraceFor(isTorEnabled: Boolean): Duration =
    if (isTorEnabled) RECONNECT_GRACE_WITH_TOR else RECONNECT_GRACE
