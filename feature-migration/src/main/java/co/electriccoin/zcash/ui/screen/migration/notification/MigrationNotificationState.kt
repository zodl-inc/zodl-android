package co.electriccoin.zcash.ui.screen.migration.notification

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class MigrationNotificationState(
    val onAllow: () -> Unit,
    val onSkip: () -> Unit,
    val onAutoSkip: () -> Unit,
    val back: BackNavigation,
)
