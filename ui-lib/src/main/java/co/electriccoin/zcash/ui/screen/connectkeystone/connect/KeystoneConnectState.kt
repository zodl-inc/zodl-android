package co.electriccoin.zcash.ui.screen.connectkeystone.connect

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class KeystoneConnectState(
    val onViewKeystoneTutorialClicked: () -> Unit,
    val back: BackNavigation,
    val onContinueClick: () -> Unit,
)
