package co.electriccoin.zcash.ui.screen.home.backup

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class WalletBackupDetailState(
    val back: BackNavigation,
    val onNextClick: () -> Unit,
    val onInfoClick: () -> Unit,
)
