package co.electriccoin.zcash.ui.common.gift

import androidx.navigation.NavGraphBuilder
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import kotlinx.coroutines.flow.Flow
import kotlin.reflect.KClass

/**
 * Routes from the shared scanners and the Integrations screen into the gift card screens.
 *
 * This and the other contracts in this file are the seam between ui-lib (the app "core") and the
 * feature-gift module. ui-lib never imports feature-gift classes — it talks exclusively to these
 * contracts, and the app module wires the implementations in via Koin (`featureGiftModule`).
 * Shaped the same way LedgerContracts.kt, MigrationContracts.kt and VotingContracts.kt shape their
 * seams. What stays in ui-lib is what the rest of the wallet needs to keep gift card secrets out of
 * addresses and contacts — the secret detector, the link prefixes and the guard results; the gift
 * card wallets, the redemption sessions and the gift screens live behind these contracts.
 */
interface GiftNavigator {
    /** Replaces the current screen (Integrations) with the gift card scanner. */
    fun openScanner()

    /** A cheap check on the shape of [text] only, used by the address scanners to hand a link over. */
    fun isGiftCardLink(text: String): Boolean

    /**
     * Replaces the address [scanner] that was handed a gift card link with the redeem screen for
     * [link]. While the scanner is not on top it keeps no link and calls [onDropped] instead.
     */
    fun replaceWithRedeem(scanner: KClass<*>, link: String, onDropped: () -> Unit = {})
}

/** The gift card part of the app's lifecycle: external links, wallet reset and startup cleanup. */
interface GiftAppHooks {
    /**
     * Whether a gift card link arrived from outside the app and the gift card scanner should be
     * opened, once the wallet is ready.
     */
    val isInAppScanRequested: Flow<Boolean>

    /** Records that a gift card link arrived from outside the app. The link itself is never kept. */
    fun requestInAppScan()

    /** Opens the gift card scanner if [requestInAppScan] was called, and clears the request. */
    fun openRequestedInAppScan()

    /** Ends every redemption session, for when the wallet the cards are redeemed into is deleted. */
    fun closeAllSessions()

    /** Erases the temporary card wallets that a redemption left on the device. */
    suspend fun sweepOrphanedWallets()
}

/** The gift card texts and images that screens outside the gift flow show. */
interface GiftResources {
    fun integrationsEntryTitle(): StringResource

    fun integrationsEntrySubtitle(): StringResource

    fun integrationsEntryIcon(): ImageResource

    /** Shown when a gift card link is entered as a swap or payment address. */
    fun swapLinkError(): StringResource

    /** Shown when a gift card link is entered as a contact address. */
    fun contactLinkError(): StringResource
}

/** Installs the gift card destinations into the wallet nav graph. */
interface GiftNavContributor {
    fun contribute(navGraphBuilder: NavGraphBuilder)
}
