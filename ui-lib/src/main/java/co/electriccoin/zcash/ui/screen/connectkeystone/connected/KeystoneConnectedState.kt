package co.electriccoin.zcash.ui.screen.connectkeystone.connected

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class KeystoneConnectedState(
    val onClose: () -> Unit,
    val back: BackNavigation,
)
