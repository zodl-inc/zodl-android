package co.electriccoin.zcash.gift

import android.net.Uri
import androidx.navigation.NavGraph
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavGraphNavigator
import androidx.navigation.NavigatorProvider
import androidx.navigation.compose.ComposeNavigator
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.redeemgift.RedeemGiftArgs
import co.electriccoin.zcash.ui.screen.redeemgift.ScanGiftCardArgs
import co.electriccoin.zcash.ui.screen.redeemgift.paste.PasteGiftCardLinkArgs
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Pins the wiring of [GiftNavContributorImpl] and [GiftResourcesImpl]: the contributor must register every gift card
 * destination on the graph it is handed, and the resources must point at the same strings and drawable that the
 * integrations entry and the swap and contact link errors used before the gift card flow moved into feature-gift.
 *
 * Registering a destination parses its route pattern through [Uri.parse], which the unit test android.jar stubs to
 * null, so [Uri.parse] is stubbed with a relaxed [Uri] that reports the fragment of the parsed string; type-safe route
 * patterns carry no fragment, so the destinations register exactly as they do on a device.
 */
class FeatureGiftImplsTest {
    @BeforeTest
    fun setUp() {
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } answers {
            val input = firstArg<String>()
            mockk<Uri>(relaxed = true) {
                every { fragment } returns input.substringAfter('#', missingDelimiterValue = "").ifEmpty { null }
            }
        }
    }

    @AfterTest
    fun tearDown() = unmockkStatic(Uri::class)

    @Test
    fun navContributor_registersAllGiftCardDestinations() {
        val graph = buildGraph { GiftNavContributorImpl().contribute(this) }

        assertNotNull(graph.findNode<ScanGiftCardArgs>(), "ScanGiftCardArgs destination is not registered")
        assertNotNull(graph.findNode<PasteGiftCardLinkArgs>(), "PasteGiftCardLinkArgs destination is not registered")
        assertNotNull(graph.findNode<RedeemGiftArgs>(), "RedeemGiftArgs destination is not registered")
        assertEquals(GIFT_DESTINATION_COUNT, graph.nodes.size())
    }

    @Test
    fun resources_integrationsEntryTitle_isRedeemGift() {
        assertEquals(stringRes(R.string.integrations_redeemGift), GiftResourcesImpl().integrationsEntryTitle())
    }

    @Test
    fun resources_integrationsEntrySubtitle_isRedeemGiftSubtitle() {
        assertEquals(
            stringRes(R.string.integrations_redeemGift_subtitle),
            GiftResourcesImpl().integrationsEntrySubtitle()
        )
    }

    @Test
    fun resources_integrationsEntryIcon_isIntegrationsGiftDrawable() {
        assertEquals(imageRes(R.drawable.ic_integrations_gift), GiftResourcesImpl().integrationsEntryIcon())
    }

    @Test
    fun resources_swapLinkError_isSwapGiftCardLinkError() {
        assertEquals(stringRes(R.string.swap_error_giftCardLink), GiftResourcesImpl().swapLinkError())
    }

    @Test
    fun resources_contactLinkError_isContactGiftCardLinkError() {
        assertEquals(stringRes(R.string.contact_error_giftCardLink), GiftResourcesImpl().contactLinkError())
    }

    private fun buildGraph(contribute: NavGraphBuilder.() -> Unit): NavGraph {
        val provider =
            NavigatorProvider().apply {
                addNavigator(NavGraphNavigator(this))
                addNavigator(ComposeNavigator())
            }
        return NavGraphBuilder(provider, START_ROUTE, null).apply(contribute).build()
    }

    private companion object {
        const val START_ROUTE = "start"
        const val GIFT_DESTINATION_COUNT = 3
    }
}
