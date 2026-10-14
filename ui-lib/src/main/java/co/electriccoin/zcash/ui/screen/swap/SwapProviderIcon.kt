package co.electriccoin.zcash.ui.screen.swap

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.imageRes

/** The logo the swap screens show for this provider. */
internal fun SwapProvider.icon(): ImageResource =
    when (this) {
        SwapProvider.NEAR -> imageRes(R.drawable.ic_provider_near)
        SwapProvider.MAYA -> imageRes(R.drawable.ic_provider_maya)
    }
