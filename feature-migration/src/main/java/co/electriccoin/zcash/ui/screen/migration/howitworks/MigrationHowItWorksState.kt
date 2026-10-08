package co.electriccoin.zcash.ui.screen.migration.howitworks

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class MigrationHowItWorksState(
    val onContinue: () -> Unit,
    val back: BackNavigation,
)
