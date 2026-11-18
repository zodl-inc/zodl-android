package co.electriccoin.zcash.ui.common.repository

/**
 * Delays, in seconds, behind the home connection status ([WalletConnectionStatusRepository]), each turned into a
 * `Duration` where it is used. Product ranges (MOB-2338):
 *
 * - At launch, while no server has been reached yet in this process: nothing for the first
 *   [CONNECTING_MESSAGE_DELAY_SECONDS] (a quick connect shows no message at all), then "Connecting…", from
 *   [STILL_CONNECTING_MESSAGE_DELAY_SECONDS] "Still Connecting…" ("Still Connecting over Tor…" with Tor on), and from
 *   [LAUNCH_DISCONNECTED_MESSAGE_DELAY_SECONDS] "Disconnected", which stays until a server is reached.
 * - Mid-session, once a server has been reached: a server that stops answering shows nothing for the first
 *   [RECONNECTING_MESSAGE_DELAY_SECONDS], then "Reconnecting…", and from [DISCONNECTED_MESSAGE_DELAY_SECONDS]
 *   "Disconnected", which stays until a server is reached again.
 * - A wallet that is reached but not up to date shows its syncing, restoring or resyncing progress only once it has
 *   been behind for [SYNCING_MESSAGE_DELAY_SECONDS], counted from the start of the episode (the synchronizer start, or
 *   the status leaving SYNCED), so a short catch-up shows nothing.
 *
 * Each delay counts while the device has a network only; "No Internet Connection" shows at once without one, and the
 * count starts afresh when the network returns. `GetHomeMessageUseCase` debounces the home message by 1 s on top, so
 * each message appears about one second after the delay listed here.
 */
internal const val CONNECTING_MESSAGE_DELAY_SECONDS = 2L

internal const val STILL_CONNECTING_MESSAGE_DELAY_SECONDS = 15L

internal const val LAUNCH_DISCONNECTED_MESSAGE_DELAY_SECONDS = 30L

internal const val RECONNECTING_MESSAGE_DELAY_SECONDS = 5L

internal const val DISCONNECTED_MESSAGE_DELAY_SECONDS = 10L

internal const val SYNCING_MESSAGE_DELAY_SECONDS = 3L
