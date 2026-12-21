package co.electriccoin.zcash.gift

import co.electriccoin.zcash.ui.common.repository.GiftCardLinkStore
import co.electriccoin.zcash.ui.common.repository.GiftCardLinkStoreImpl
import co.electriccoin.zcash.ui.screen.redeemgift.RecordingNavigationRouter
import co.electriccoin.zcash.ui.screen.redeemgift.RedeemGiftArgs
import co.electriccoin.zcash.ui.screen.redeemgift.ScanGiftCardArgs
import co.electriccoin.zcash.ui.screen.redeemgift.navigateToRedeemGiftCard
import co.electriccoin.zcash.ui.screen.scan.ScanArgs
import co.electriccoin.zcash.ui.screen.scan.ScanGenericAddressArgs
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
    private val stashedLinks = mutableListOf<String>()

    private val links = GiftCardLinkStoreImpl()

    private val store =
        object : GiftCardLinkStore by links {
            override fun stash(link: String): String = links.stash(link).also { stashedLinks += link }
        }

    private val router = RecordingNavigationRouter()

    private val navigator = GiftNavigatorImpl(router, navigateToRedeemGiftCard(store, router))

    @Test
    fun giftCardLinksAreRecognised() {
        assertTrue(navigator.isGiftCardLink(" $LINK\n"))
        assertFalse(navigator.isGiftCardLink("zcash:u1address"))
    }

    @Test
    fun redeemReplacesTheScannerWithTheLinkStashed() {
        router.routeOnTop = ScanGenericAddressArgs::class

        navigator.replaceWithRedeem(ScanGenericAddressArgs::class, LINK)

        val args = assertIs<RedeemGiftArgs>(router.replacedRoutes.single())
        assertEquals(LINK, store.take(args.linkId))
        assertFalse(args.linkId.contains(LINK))
    }

    /** The back gesture pops the scanner, which may still decode a gift card while it slides out. */
    @Test
    fun aLinkScannedAfterTheScannerWasLeftOpensNothingAndIsNotStashed() {
        router.routeOnTop = ScanArgs::class

        navigator.replaceWithRedeem(ScanGenericAddressArgs::class, LINK)

        assertTrue(router.replacedRoutes.isEmpty())
        assertTrue(stashedLinks.isEmpty())
    }

    @Test
    fun openScannerReplacesTheCurrentScreenWithTheGiftCardScanner() {
        navigator.openScanner()

        assertEquals(listOf<Any>(ScanGiftCardArgs()), router.replacedRoutes)
    }
}

private const val LINK = "https://gift.zodl.com/#v=1&key=zgift1test&height=3100000"
