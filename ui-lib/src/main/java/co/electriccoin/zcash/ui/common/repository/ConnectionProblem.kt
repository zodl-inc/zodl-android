package co.electriccoin.zcash.ui.common.repository

/**
 * Why the wallet can't sync, as [walletConnectionStatusFlow] decides it from the phone's network and the synchronizer.
 */
enum class ConnectionProblem {
    /**
     * The phone has no network, whatever the synchronizer says, or no server was reached for
     * [UNCONFIRMED_NETWORK_GRACE] over a network whose internet access Android has not confirmed.
     */
    OFFLINE,

    /** The phone's network has confirmed internet access, but no server was reached for as long as Home waits. */
    SERVER_UNREACHABLE,
}
