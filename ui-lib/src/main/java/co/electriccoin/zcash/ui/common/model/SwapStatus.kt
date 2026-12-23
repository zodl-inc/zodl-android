package co.electriccoin.zcash.ui.common.model

enum class SwapStatus(
    val value: String
) {
    INCOMPLETE_DEPOSIT("INCOMPLETE_DEPOSIT"),
    PENDING("PENDING"),
    SUCCESS("SUCCESS"),
    REFUNDED("REFUNDED"),
    FAILED("FAILED"),
    PROCESSING("PROCESSING"),
    EXPIRED("EXPIRED");

    val isTerminal: Boolean
        get() = hasOutcome || this == EXPIRED

    /**
     * Whether the swap ended with an outcome the provider reported: completed, refunded or failed, not expired. A saved
     * outcome is never downgraded: a later answer without one is ignored, while another outcome may replace it.
     */
    val hasOutcome: Boolean
        get() = this == SUCCESS || this == REFUNDED || this == FAILED
}
