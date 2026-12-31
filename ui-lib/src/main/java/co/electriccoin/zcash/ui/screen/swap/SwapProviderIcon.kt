package co.electriccoin.zcash.ui.screen.swap

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.design.util.ImageResource

/** The logo the swap screens show for this provider. */
internal fun SwapProvider.icon(): ImageResource.ByDrawable =
    when (this) {
        SwapProvider.NEAR -> ImageResource.ByDrawable(R.drawable.ic_provider_near)
        SwapProvider.MAYA -> ImageResource.ByDrawable(R.drawable.ic_provider_maya)
        SwapProvider.FLASHNET -> ImageResource.ByDrawable(R.drawable.ic_provider_flashnet)
    }
