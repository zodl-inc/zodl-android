package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.gift.FakeGiftAppHooks
import co.electriccoin.zcash.ui.screen.redeemgift.RecordingNavigationRouter
import co.electriccoin.zcash.ui.screen.scan.thirdparty.ThirdPartyScan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Gift card links that come from outside the app are never parsed nor redeemed: like ZIP 321 `zcash:` URIs, they only
 * make the app ask the user to scan the card with the app itself. Only the host is matched here; what the gift card
 * flow does with the request is covered on its side of [co.electriccoin.zcash.ui.common.gift.GiftAppHooks].
 */
class ExternalGiftCardLinkTest {
    @Test
    fun externalGiftLinkRequestsAnInAppScanWithoutNavigating() {
        val hooks = FakeGiftAppHooks()
        val router = RecordingNavigationRouter()

        assertTrue(HandleExternalLinkUseCase(hooks, router)(host = "gift.zodl.com", isRedelivery = false))

        assertTrue(hooks.isInAppScanRequested.value)
        assertTrue(router.forwardedRoutes.isEmpty())
        assertTrue(router.replacedRoutes.isEmpty())
    }

    @Test
    fun hostIsMatchedIgnoringCase() {
        val hooks = FakeGiftAppHooks()

        assertTrue(HandleExternalLinkUseCase(hooks, RecordingNavigationRouter())("GIFT.ZODL.COM", isRedelivery = false))
        assertTrue(hooks.isInAppScanRequested.value)
    }

    @Test
    fun redeliveredGiftLinkDoesNotAskAgain() {
        val hooks = FakeGiftAppHooks()
        val router = RecordingNavigationRouter()

        assertTrue(HandleExternalLinkUseCase(hooks, router)(host = "gift.zodl.com", isRedelivery = true))

        assertFalse(hooks.isInAppScanRequested.value)
        assertTrue(router.forwardedRoutes.isEmpty())
    }

    @Test
    fun zcashUriStillGoesToTheThirdPartyScanScreen() {
        val hooks = FakeGiftAppHooks()
        val router = RecordingNavigationRouter()

        assertFalse(HandleExternalLinkUseCase(hooks, router)(host = null, isRedelivery = false))

        assertEquals(listOf<Any>(ThirdPartyScan), router.forwardedRoutes)
        assertFalse(hooks.isInAppScanRequested.value)
    }

    @Test
    fun otherHostsAreNotTreatedAsGiftLinks() {
        val hooks = FakeGiftAppHooks()
        val router = RecordingNavigationRouter()

        assertFalse(HandleExternalLinkUseCase(hooks, router)("gift.zodl.com.evil.example", isRedelivery = false))

        assertFalse(hooks.isInAppScanRequested.value)
        assertEquals(listOf<Any>(ThirdPartyScan), router.forwardedRoutes)
    }
}
