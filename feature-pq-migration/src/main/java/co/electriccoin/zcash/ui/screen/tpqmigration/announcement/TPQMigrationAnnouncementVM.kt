package co.electriccoin.zcash.ui.screen.tpqmigration.announcement

import androidx.lifecycle.ViewModel
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.repository.TPQMigrationSelectionRepository
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.screen.tpqmigration.selectfunds.TPQMigrationSelectFundsArgs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class TPQMigrationAnnouncementVM(
    private val navigationRouter: NavigationRouter,
    private val selectionRepository: TPQMigrationSelectionRepository,
    private val tpqMigrationEntry: TPQMigrationEntry,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    val state: StateFlow<TPQMigrationAnnouncementState> =
        MutableStateFlow(
            TPQMigrationAnnouncementState.create(
                onNotNow = ::onNotNow,
                onMoveFunds = ::onMoveFunds,
                back = predictiveBack
            )
        )

    private fun onBack() = navigationRouter.back()

    /** Not Now closes the sheet and the Home banner for good; closing the sheet any other way keeps the banner. */
    private fun onNotNow() {
        tpqMigrationEntry.onAnnouncementDismissed()
        navigationRouter.back()
    }

    /** Every visit starts from the default selection (transparent only, shielded at max). */
    private fun onMoveFunds() {
        selectionRepository.clear()
        navigationRouter.replace(TPQMigrationSelectFundsArgs)
    }
}
