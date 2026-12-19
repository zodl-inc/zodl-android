package co.electriccoin.zcash.ui.common.gift

import co.electriccoin.zcash.ui.common.repository.GiftCardLinkPrefixes
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.reflect.KClass

/**
 * Records the links ui-lib hands to the redeem flow. Links are recognised by [GiftCardLinkPrefixes], as the
 * real navigator does.
 */
class FakeGiftNavigator : GiftNavigator {
    val redeemedLinks = mutableListOf<String>()

    /** The scanner each of [redeemedLinks] was to replace. */
    val replacedScanners = mutableListOf<KClass<*>>()

    /** Makes the navigation behave as under a prompt: no link is taken and the scanner is told so. */
    var isNavigationDropped = false

    override fun openScanner() = Unit

    override fun isGiftCardLink(text: String): Boolean = GiftCardLinkPrefixes.matches(text)

    override fun replaceWithRedeem(scanner: KClass<*>, link: String, onDropped: () -> Unit) {
        if (isNavigationDropped) {
            onDropped()
            return
        }
        replacedScanners += scanner
        redeemedLinks += link
    }
}

/** Records whether ui-lib requested the in-app gift card scan; the other lifecycle calls do nothing. */
class FakeGiftAppHooks : GiftAppHooks {
    override val isInAppScanRequested = MutableStateFlow(false)

    override fun requestInAppScan() {
        isInAppScanRequested.value = true
    }

    override fun openRequestedInAppScan() = Unit

    override fun closeAllSessions() = Unit

    override suspend fun sweepOrphanedWallets() = Unit
}

/** Plain texts standing in for the gift card resources, which live in the feature-gift module. */
object FakeGiftResources : GiftResources {
    override fun integrationsEntryTitle(): StringResource = stringRes("Redeem Gift Card")

    override fun integrationsEntrySubtitle(): StringResource = stringRes("Redeem subtitle")

    override fun integrationsEntryIcon(): ImageResource = ImageResource.ByDrawable(1)

    override fun swapLinkError(): StringResource = stringRes("Gift card links can't be used as swap addresses.")

    override fun contactLinkError(): StringResource = stringRes("Gift card links can't be saved as contacts.")
}
