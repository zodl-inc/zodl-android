package co.electriccoin.zcash.ui.common.repository

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * How long the wallet must fail to reach a server after a start (a launch, a new synchronizer, a resume after a long
 * stop) before Home says "Connecting…" (MOB-2338): a quick connect shows no message at all.
 *
 * All delays in this file are counted by [walletConnectionStatusFlow], in foreground time only.
 * `GetHomeMessageUseCase` debounces the message by 1 s on top, so each message appears about one second after the
 * delay listed here.
 */
internal val CONNECTING_MESSAGE_DELAY = 2.seconds

/** When [CONNECTING_MESSAGE_DELAY]'s message becomes "Still Connecting…", counted from the same start. */
internal val STILL_CONNECTING_MESSAGE_DELAY = 15.seconds

/** When a start that reaches no server becomes [ConnectionProblem.SERVER_UNREACHABLE], counted from the same start. */
internal val CONNECTING_SERVER_UNREACHABLE_DELAY = 30.seconds

/**
 * [CONNECTING_SERVER_UNREACHABLE_DELAY] while Tor is on: Tor bootstraps its circuits at a start, which takes up to 60 s
 * before a server can answer at all, so a slow but healthy start must not read as a problem. The same time as
 * [RECONNECT_GRACE_WITH_TOR], for the same reason. Until then such a start does not read as
 * [ConnectionProblem.OFFLINE] over an unconfirmed network either.
 */
internal val CONNECTING_SERVER_UNREACHABLE_DELAY_WITH_TOR = 75.seconds

internal fun connectingServerUnreachableDelayFor(isTorEnabled: Boolean): Duration =
    if (isTorEnabled) CONNECTING_SERVER_UNREACHABLE_DELAY_WITH_TOR else CONNECTING_SERVER_UNREACHABLE_DELAY

/** How long a server that answered earlier in this run must stay silent before Home says "Reconnecting…". */
internal val RECONNECTING_MESSAGE_DELAY = 5.seconds

/** When the silence of [RECONNECTING_MESSAGE_DELAY] becomes [ConnectionProblem.SERVER_UNREACHABLE]. */
internal val RECONNECTING_SERVER_UNREACHABLE_DELAY = 10.seconds

/**
 * How long a wallet must reach no server over a network that Android leaves unconfirmed (a captive portal, a failed
 * validation, a VPN that blocks it) before it reads as [ConnectionProblem.OFFLINE]. It counts from the later of the
 * two, and a network that is missing altogether needs no such wait. A start over Tor also waits at least
 * [CONNECTING_SERVER_UNREACHABLE_DELAY_WITH_TOR] from its beginning.
 */
internal val UNCONFIRMED_NETWORK_GRACE = 20.seconds
