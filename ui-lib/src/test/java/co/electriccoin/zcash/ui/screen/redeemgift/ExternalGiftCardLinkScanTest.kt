package co.electriccoin.zcash.ui.screen.redeemgift

import co.electriccoin.zcash.ui.common.gift.InAppGiftAppHooks
import co.electriccoin.zcash.ui.common.repository.GiftCardLinkStoreImpl
import co.electriccoin.zcash.ui.common.repository.GiftCardRepository
import co.electriccoin.zcash.ui.common.usecase.NavigateToRedeemGiftCardUseCase
import io.mockk.confirmVerified
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A gift card link that came from outside the app only opens the gift card scanner, asking the user to scan the card
 * with the app; the link itself is never kept. What the scanner then does with an in-app scan is covered by
 * [ScanGiftCardVMTest].
 */
class ExternalGiftCardLinkScanTest {
    @Test
    fun externalGiftLinkOpensTheGiftCardScannerWithoutKeepingTheLink() {
        val store = spyk(GiftCardLinkStoreImpl())
        val giftCardRepository = mockk<GiftCardRepository>()
        val router = RecordingNavigationRouter()
        val navigateToRedeemGiftCard = NavigateToRedeemGiftCardUseCase(giftCardRepository, store, router)
        val hooks = InAppGiftAppHooks(store, giftCardRepository, navigateToRedeemGiftCard, mockk())

        hooks.requestInAppScan()
        assertTrue(store.isInAppScanRequested.value)
        assertTrue(router.forwardedRoutes.isEmpty())

        hooks.openRequestedInAppScan()

        assertEquals(listOf<Any>(ScanGiftCardArgs(isFromExternalLink = true)), router.forwardedRoutes)
        assertTrue(router.replacedRoutes.isEmpty())
        assertFalse(store.isInAppScanRequested.value)
        verify(exactly = 0) { store.stash(any()) }
        confirmVerified(giftCardRepository)
    }

    @Test
    fun noScannerIsOpenedWithoutARequest() {
        val router = RecordingNavigationRouter()

        NavigateToRedeemGiftCardUseCase(mockk(), GiftCardLinkStoreImpl(), router).openRequestedInAppScan()

        assertTrue(router.forwardedRoutes.isEmpty())
    }
}
