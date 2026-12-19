package co.electriccoin.zcash.gift

import androidx.navigation.NavGraphBuilder
import androidx.navigation.toRoute
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.gift.GiftAppHooks
import co.electriccoin.zcash.ui.common.gift.GiftNavContributor
import co.electriccoin.zcash.ui.common.gift.GiftNavigator
import co.electriccoin.zcash.ui.common.gift.GiftResources
import co.electriccoin.zcash.ui.common.repository.GiftCardLinkStore
import co.electriccoin.zcash.ui.common.repository.GiftCardRepository
import co.electriccoin.zcash.ui.common.usecase.NavigateToRedeemGiftCardUseCase
import co.electriccoin.zcash.ui.common.usecase.SweepOrphanedGiftCardWalletsUseCase
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.redeemgift.RedeemGiftArgs
import co.electriccoin.zcash.ui.screen.redeemgift.RedeemGiftScreen
import co.electriccoin.zcash.ui.screen.redeemgift.ScanGiftCardArgs
import co.electriccoin.zcash.ui.screen.redeemgift.ScanGiftCardScreen
import co.electriccoin.zcash.ui.screen.redeemgift.paste.PasteGiftCardLinkArgs
import co.electriccoin.zcash.ui.screen.redeemgift.paste.PasteGiftCardLinkScreen
import co.electriccoin.zcash.ui.screenComposable
import kotlinx.coroutines.flow.Flow
import kotlin.reflect.KClass

class GiftNavigatorImpl(
    private val navigationRouter: NavigationRouter,
    private val navigateToRedeemGiftCard: NavigateToRedeemGiftCardUseCase,
) : GiftNavigator {
    override fun openScanner() = navigationRouter.replace(ScanGiftCardArgs())

    override fun isGiftCardLink(text: String): Boolean = navigateToRedeemGiftCard.isGiftCardLink(text)

    override fun replaceWithRedeem(scanner: KClass<*>, link: String, onDropped: () -> Unit) =
        navigateToRedeemGiftCard.replaceWithRedeem(scanner, link, onDropped)
}

class GiftAppHooksImpl(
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

class GiftResourcesImpl : GiftResources {
    override fun integrationsEntryTitle(): StringResource = stringRes(R.string.integrations_redeemGift)

    override fun integrationsEntrySubtitle(): StringResource = stringRes(R.string.integrations_redeemGift_subtitle)

    override fun integrationsEntryIcon(): ImageResource = imageRes(R.drawable.ic_integrations_gift)

    override fun swapLinkError(): StringResource = stringRes(R.string.swap_error_giftCardLink)

    override fun contactLinkError(): StringResource = stringRes(R.string.contact_error_giftCardLink)
}

class GiftNavContributorImpl : GiftNavContributor {
    override fun contribute(navGraphBuilder: NavGraphBuilder) {
        with(navGraphBuilder) {
            screenComposable<ScanGiftCardArgs> { ScanGiftCardScreen(it.toRoute()) }
            screenComposable<PasteGiftCardLinkArgs> { PasteGiftCardLinkScreen() }
            screenComposable<RedeemGiftArgs> { RedeemGiftScreen(it.toRoute()) }
        }
    }
}
