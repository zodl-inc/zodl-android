package co.electriccoin.zcash.ui.screen.migration.battery

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class MigrationBatteryState(
    val onAllow: () -> Unit,
    val onSkip: () -> Unit,
    val onAutoSkip: () -> Unit,
    val back: BackNavigation,
)
