package co.electriccoin.zcash.ui.common.repository

/**
 * Prefixes of the links the redeem flow accepts. Only the shape is checked here; the SDK parses the link.
 */
object GiftCardLinkPrefixes {
    private const val ZODL = "https://gift.zodl.com/#"

    /** The same host written without the `/` that browsers insert before the fragment. */
    private const val ZODL_BARE = "https://gift.zodl.com#"
    private const val VIZOR = "https://link.vizor.cash/payment-links/open#"

    private val all = listOf(ZODL, ZODL_BARE, VIZOR)

    fun matches(value: String): Boolean {
        val trimmed = value.trim()
        return all.any { trimmed.startsWith(it, ignoreCase = true) }
    }

    fun isStartOfAny(value: String): Boolean {
        val trimmed = value.trim()
        return all.any { it.startsWith(trimmed, ignoreCase = true) }
    }
}
