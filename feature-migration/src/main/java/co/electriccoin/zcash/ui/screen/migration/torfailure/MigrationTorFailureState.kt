package co.electriccoin.zcash.ui.screen.migration.torfailure

import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation

/** [onContinueWithoutTor] is null while the phone is offline: giving up Tor would not help then. */
data class MigrationTorFailureState(
    val onContinueWithoutTor: (() -> Unit)?,
    val onTryAgain: () -> Unit,
    override val back: BackNavigation,
) : ModalBottomSheetState
