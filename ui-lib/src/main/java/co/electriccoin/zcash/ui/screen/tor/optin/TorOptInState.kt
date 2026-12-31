package co.electriccoin.zcash.ui.screen.tor.optin

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class TorOptInState(
    val onEnableClick: () -> Unit,
    val back: BackNavigation,
    val onSkipClick: () -> Unit,
)
