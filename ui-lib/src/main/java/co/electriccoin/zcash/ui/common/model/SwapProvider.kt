package co.electriccoin.zcash.ui.common.model

import kotlinx.serialization.Serializable

/**
 * Discriminates the swap liquidity provider a [SwapQuote] / swap came from. [value] is the stable,
 * persisted token written into `TransactionSwapMetadata.provider` (a String) — keep it stable so existing
 * metadata keeps resolving, and it also names the provider's asset cache. It is intentionally decoupled from
 * the SwapKit API provider strings: a SwapKit-routed provider's quote provider ids and `/tokens` namespace
 * live in its `SwapkitProviderConfig`.
 */
@Serializable
enum class SwapProvider(
    val value: String,
    /**
     * Whether every swap deposits to the same provider address. Such a provider's swaps are told apart by
     * their deposit transaction id, never by the deposit address.
     */
    val isDepositAddressShared: Boolean,
) {
    NEAR("near", isDepositAddressShared = false),
    MAYA("maya", isDepositAddressShared = true),
    FLASHNET("flashnet", isDepositAddressShared = true),
    ;

    companion object {
        /** Parses a persisted [value] back to a [SwapProvider]; defaults to [NEAR] (the legacy provider). */
        fun from(value: String): SwapProvider =
            entries.firstOrNull { it.value.equals(value, ignoreCase = true) } ?: NEAR
    }
}
