package co.electriccoin.zcash.ui.screen.swap.info

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.design.util.ImageResource
import io.mockk.every
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals

/** [SwapInfoVM] shows the logo of every provider the app quotes, and none of a provider that is switched off. */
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
}
