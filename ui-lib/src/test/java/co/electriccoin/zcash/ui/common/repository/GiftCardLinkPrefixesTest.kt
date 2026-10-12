package co.electriccoin.zcash.ui.common.repository

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GiftCardLinkPrefixesTest {
    @Test
    fun prefixCheckAcceptsOnlyGiftCardLinks() {
        assertTrue(GiftCardLinkPrefixes.matches(LINK))
        assertTrue(GiftCardLinkPrefixes.matches("  $LINK "))
        assertTrue(GiftCardLinkPrefixes.matches("https://link.vizor.cash/payment-links/open#v1=abc"))
        assertTrue(GiftCardLinkPrefixes.matches("https://gift.zodl.com#v=1&key=zgift1abc&height=1"))
        assertFalse(GiftCardLinkPrefixes.matches("https://gift.zodl.com/about"))
        assertFalse(GiftCardLinkPrefixes.matches("https://gift.zodl.com.evil.example/#v=1"))
        assertFalse(GiftCardLinkPrefixes.matches("zcash:u1address"))
        assertFalse(GiftCardLinkPrefixes.matches(""))
    }

    private companion object {
        const val LINK = "https://gift.zodl.com/#v=1&key=zgift1test&height=3100000"
    }
}
