package co.electriccoin.zcash.gift

import co.electriccoin.zcash.ui.common.repository.GiftCardLinkStoreImpl
import co.electriccoin.zcash.ui.common.repository.GiftCardRepository
import co.electriccoin.zcash.ui.common.usecase.NavigateToRedeemGiftCardUseCase
import co.electriccoin.zcash.ui.common.usecase.SweepOrphanedGiftCardWalletsUseCase
import co.electriccoin.zcash.ui.screen.redeemgift.RecordingNavigationRouter
import co.electriccoin.zcash.ui.screen.redeemgift.ScanGiftCardArgs
import io.mockk.coVerify
import io.mockk.confirmVerified
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A gift card link that came from outside the app only opens the gift card scanner, asking the user to scan the card
 * with the app; the link itself is never kept. ui-lib's ExternalGiftCardLinkTest covers which links count as gift card
 * links, and [co.electriccoin.zcash.ui.screen.redeemgift.ScanGiftCardVMTest] what the scanner then does.
 */
class GiftAppHooksImplTest {
    private val store = spyk(GiftCardLinkStoreImpl())

    private val giftCardRepository = mockk<GiftCardRepository>(relaxUnitFun = true)

    private val router = RecordingNavigationRouter()

    private val hooks =
        GiftAppHooksImpl(
            giftCardLinkStore = store,
            giftCardRepository = giftCardRepository,
            navigateToRedeemGiftCard = NavigateToRedeemGiftCardUseCase(giftCardRepository, store, router),
            sweepOrphanedGiftCardWallets = SweepOrphanedGiftCardWalletsUseCase(giftCardRepository),
        )

    @Test
    fun externalGiftLinkOpensTheGiftCardScannerWithoutKeepingTheLink() {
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
        hooks.openRequestedInAppScan()

        assertTrue(router.forwardedRoutes.isEmpty())
    }

    @Test
    fun walletResetClosesEverySession() {
        hooks.closeAllSessions()

        verify(exactly = 1) { giftCardRepository.closeAllSessions() }
    }

    @Test
    fun startupSweepErasesOrphanedCardWallets() =
        runTest {
            hooks.sweepOrphanedWallets()

            coVerify(exactly = 1) { giftCardRepository.sweepOrphanedCardWallets() }
        }
}
