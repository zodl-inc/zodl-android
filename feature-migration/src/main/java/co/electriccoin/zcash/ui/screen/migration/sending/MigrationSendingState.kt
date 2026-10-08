package co.electriccoin.zcash.ui.screen.migration.sending

import co.electriccoin.zcash.ui.common.model.migration.MigrationTransferFailureState
import co.electriccoin.zcash.ui.design.util.BackNavigation

data class MigrationSendingState(
    val failureSheet: MigrationTransferFailureState? = null,
    val back: BackNavigation = BackNavigation.BackHandler {},
)
