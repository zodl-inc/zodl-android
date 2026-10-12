package co.electriccoin.zcash.ui.common.gift

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.repository.GiftCardLinkStore
import co.electriccoin.zcash.ui.common.repository.GiftCardRepository
import co.electriccoin.zcash.ui.common.usecase.NavigateToRedeemGiftCardUseCase
import co.electriccoin.zcash.ui.common.usecase.SweepOrphanedGiftCardWalletsUseCase
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.redeemgift.ScanGiftCardArgs
import kotlinx.coroutines.flow.Flow

class InAppGiftNavigator(
    private val navigationRouter: NavigationRouter,
    private val navigateToRedeemGiftCard: NavigateToRedeemGiftCardUseCase,
) : GiftNavigator {
    override fun openScanner() = navigationRouter.replace(ScanGiftCardArgs())

    override fun isGiftCardLink(text: String): Boolean = navigateToRedeemGiftCard.isGiftCardLink(text)

    override fun replaceWithRedeem(link: String) = navigateToRedeemGiftCard.replaceWithRedeem(link)
}

class InAppGiftAppHooks(
    private val giftCardLinkStore: GiftCardLinkStore,
    private val giftCardRepository: GiftCardRepository,
    private val navigateToRedeemGiftCard: NavigateToRedeemGiftCardUseCase,
    private val sweepOrphanedGiftCardWallets: SweepOrphanedGiftCardWalletsUseCase,
) : GiftAppHooks {
    override val isInAppScanRequested: Flow<Boolean> = giftCardLinkStore.isInAppScanRequested

    override fun requestInAppScan() = giftCardLinkStore.requestInAppScan()

    override fun openRequestedInAppScan() = navigateToRedeemGiftCard.openRequestedInAppScan()

    override fun closeAllSessions() = giftCardRepository.closeAllSessions()

    override suspend fun sweepOrphanedWallets() = sweepOrphanedGiftCardWallets()
}

class InAppGiftResources : GiftResources {
    override fun integrationsEntryTitle() = stringRes(R.string.integrations_redeemGift)

    override fun integrationsEntrySubtitle() = stringRes(R.string.integrations_redeemGift_subtitle)

    override fun integrationsEntryIcon() = imageRes(R.drawable.ic_integrations_gift)

    override fun swapLinkError() = stringRes(R.string.swap_error_giftCardLink)

    override fun contactLinkError() = stringRes(R.string.contact_error_giftCardLink)
}
