package co.electriccoin.zcash.ui.common.repository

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

/** How long a server that answered earlier in this run must stay silent before Home says "Reconnecting…". */
internal val RECONNECTING_MESSAGE_DELAY = 5.seconds

/** When the silence of [RECONNECTING_MESSAGE_DELAY] becomes [ConnectionProblem.SERVER_UNREACHABLE]. */
internal val RECONNECTING_SERVER_UNREACHABLE_DELAY = 10.seconds

/**
 * How long a wallet must reach no server over a network that Android leaves unconfirmed (a captive portal, a failed
 * validation, a VPN that blocks it) before it reads as [ConnectionProblem.OFFLINE]. It counts from the later of the
 * two, and a network that is missing altogether needs no such wait.
 */
internal val UNCONFIRMED_NETWORK_GRACE = 20.seconds
