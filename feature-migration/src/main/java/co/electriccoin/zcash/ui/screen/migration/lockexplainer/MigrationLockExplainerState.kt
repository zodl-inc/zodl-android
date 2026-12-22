package co.electriccoin.zcash.ui.screen.migration.lockexplainer

import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation

data class MigrationLockExplainerState(
    val onGotIt: () -> Unit,
    override val back: BackNavigation,
) : ModalBottomSheetState
