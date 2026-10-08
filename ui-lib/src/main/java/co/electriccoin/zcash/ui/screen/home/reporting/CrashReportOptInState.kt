package co.electriccoin.zcash.ui.screen.home.reporting

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class CrashReportOptInState(
    val back: BackNavigation,
    val onOptOutClick: () -> Unit,
    val onOptInClick: () -> Unit,
)
