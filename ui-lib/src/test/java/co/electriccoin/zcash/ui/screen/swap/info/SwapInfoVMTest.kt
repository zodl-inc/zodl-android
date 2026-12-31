package co.electriccoin.zcash.ui.screen.swap.info

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.ExternalUrl
import co.electriccoin.zcash.ui.util.CURRENCY_TICKER
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [SwapInfoVM] shows the logo of every provider the app quotes, and none of a provider that is switched off, with
 * the sheet's copy built in the state.
 */
class SwapInfoVMTest {
    @Test
    fun onlyTheActiveProvidersShowTheirLogo() {
        val swapRepository =
            mockk<SwapRepository> { every { providers } returns listOf(SwapProvider.NEAR, SwapProvider.MAYA) }

        val vm = SwapInfoVM(navigationRouter = mockk<NavigationRouter>(relaxed = true), swapRepository = swapRepository)

        assertEquals(
            listOf(
                ImageResource.ByDrawable(R.drawable.ic_provider_maya),
                ImageResource.ByDrawable(R.drawable.ic_provider_near),
            ),
            vm.state.value.providerIcons
        )
    }

    /** The sheet's copy comes from the state: the title, the message and both buttons, Dismiss being primary. */
    @Test
    fun theCopyAndTheButtonsComeFromTheState() {
        val navigationRouter = mockk<NavigationRouter>(relaxed = true)
        val swapRepository = mockk<SwapRepository> { every { providers } returns listOf(SwapProvider.NEAR) }

        val state = SwapInfoVM(navigationRouter = navigationRouter, swapRepository = swapRepository).state.value

        assertEquals(stringRes(R.string.swapAndPay_help_swapWith), state.title)
        assertEquals(
            stringRes(R.string.swap_info_message_near, CURRENCY_TICKER, CURRENCY_TICKER, CURRENCY_TICKER),
            state.message
        )
        assertEquals(stringRes(co.electriccoin.zcash.ui.design.R.string.general_dismiss), state.primaryButton.text)
        assertEquals(stringRes(R.string.swap_info_learn_more), state.secondaryButton.text)

        state.primaryButton.onClick()
        verify(exactly = 1) { navigationRouter.back() }

        state.secondaryButton.onClick()
        verify(exactly = 1) { navigationRouter.replace(any<ExternalUrl>()) }
    }

    @Test
    fun mayaOfferedShowsTheMayaMessage() {
        val swapRepository =
            mockk<SwapRepository> { every { providers } returns listOf(SwapProvider.NEAR, SwapProvider.MAYA) }

        val state =
            SwapInfoVM(navigationRouter = mockk<NavigationRouter>(relaxed = true), swapRepository = swapRepository)
                .state.value

        assertEquals(stringRes(R.string.swap_info_message), state.message)
    }

    @Test
    fun nearAloneShowsOnlyTheNearLogo() {
        val swapRepository = mockk<SwapRepository> { every { providers } returns listOf(SwapProvider.NEAR) }

        val state =
            SwapInfoVM(navigationRouter = mockk<NavigationRouter>(relaxed = true), swapRepository = swapRepository)
                .state.value

        assertEquals(listOf(ImageResource.ByDrawable(R.drawable.ic_provider_near)), state.providerIcons)
    }
}
