package co.electriccoin.zcash.ui.common.gift

import co.electriccoin.zcash.ui.common.repository.GiftCardLinkPrefixes
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Records what ui-lib asks of the gift card flow. Links are recognised by [GiftCardLinkPrefixes], as the
 * real navigator does.
 */
class FakeGiftNavigator : GiftNavigator {
    var openScannerCount = 0
        private set

    val redeemedLinks = mutableListOf<String>()

    override fun openScanner() {
        openScannerCount++
    }

    override fun isGiftCardLink(text: String): Boolean = GiftCardLinkPrefixes.matches(text)

    override fun replaceWithRedeem(link: String) {
        redeemedLinks += link
    }
}

/** Records the gift card lifecycle calls ui-lib makes. */
class FakeGiftAppHooks : GiftAppHooks {
    override val isInAppScanRequested = MutableStateFlow(false)

    var openRequestedInAppScanCount = 0
        private set

    var closeAllSessionsCount = 0
        private set

    var sweepCount = 0
        private set

    override fun requestInAppScan() {
        isInAppScanRequested.value = true
    }

    override fun openRequestedInAppScan() {
        openRequestedInAppScanCount++
    }

    override fun closeAllSessions() {
        closeAllSessionsCount++
    }

    override suspend fun sweepOrphanedWallets() {
        sweepCount++
    }
}

/** Plain texts standing in for the gift card resources, which live in the feature-gift module. */
object FakeGiftResources : GiftResources {
    override fun integrationsEntryTitle(): StringResource = stringRes("Redeem Gift Card")

    override fun integrationsEntrySubtitle(): StringResource = stringRes("Redeem subtitle")

    override fun integrationsEntryIcon(): ImageResource = ImageResource.ByDrawable(1)

    override fun swapLinkError(): StringResource = stringRes("Gift card links can't be used as swap addresses.")

    override fun contactLinkError(): StringResource = stringRes("Gift card links can't be saved as contacts.")
}
