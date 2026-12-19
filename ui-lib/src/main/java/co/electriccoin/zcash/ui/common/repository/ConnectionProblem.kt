package co.electriccoin.zcash.ui.common.repository

/**
 * Why the wallet can't sync. The SDK reports both as [cash.z.ecc.android.sdk.Synchronizer.Status.DISCONNECTED], so the
 * app tells them apart by asking the phone whether it has a working internet connection.
 */
enum class ConnectionProblem {
    /** The phone has no working internet connection. */
    OFFLINE,

    /** The phone is online, but the server doesn't answer. */
    SERVER_UNREACHABLE,
}
