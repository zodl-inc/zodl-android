package co.electriccoin.zcash.ui.screen.scan.thirdparty

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class ThirdPartyScanState(
    val onScanClick: () -> Unit,
    val back: BackNavigation,
)
