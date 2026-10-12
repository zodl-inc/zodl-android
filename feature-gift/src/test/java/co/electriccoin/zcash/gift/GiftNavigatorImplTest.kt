package co.electriccoin.zcash.gift

import co.electriccoin.zcash.ui.common.repository.GiftCardLinkStoreImpl
import co.electriccoin.zcash.ui.screen.redeemgift.RecordingNavigationRouter
import co.electriccoin.zcash.ui.screen.redeemgift.RedeemGiftArgs
import co.electriccoin.zcash.ui.screen.redeemgift.ScanGiftCardArgs
import co.electriccoin.zcash.ui.screen.redeemgift.navigateToRedeemGiftCard
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The gift card flow's side of the address scanners' hand-over (ui-lib's ScanGiftCardLinkTest covers the scanners'
 * side): a link is recognised by its shape and reaches the redeem screen by id only, so it never ends up in a
 * navigation route.
 */
class GiftNavigatorImplTest {
    private val store = GiftCardLinkStoreImpl()

    private val router = RecordingNavigationRouter()

    private val navigator = GiftNavigatorImpl(router, navigateToRedeemGiftCard(store, router))

    @Test
    fun giftCardLinksAreRecognised() {
        assertTrue(navigator.isGiftCardLink(" $LINK\n"))
        assertFalse(navigator.isGiftCardLink("zcash:u1address"))
    }

    @Test
    fun redeemReplacesTheScannerWithTheLinkStashed() {
        navigator.replaceWithRedeem(LINK)

        val args = assertIs<RedeemGiftArgs>(router.replacedRoutes.single())
        assertEquals(LINK, store.take(args.linkId))
        assertFalse(args.linkId.contains(LINK))
    }

    @Test
    fun openScannerReplacesTheCurrentScreenWithTheGiftCardScanner() {
        navigator.openScanner()

        assertEquals(listOf<Any>(ScanGiftCardArgs()), router.replacedRoutes)
    }

    private companion object {
        const val LINK = "https://gift.zodl.com/#v=1&key=zgift1test&height=3100000"
    }
}
