package co.electriccoin.zcash.ui.screen.tpqmigration.announcement

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.repository.TPQMigrationSelectionRepositoryImpl
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry
import co.electriccoin.zcash.ui.screen.tpqmigration.selectfunds.TPQMigrationSelectFundsArgs
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals

class TPQMigrationAnnouncementVMTest {
    private val router = mockk<NavigationRouter>(relaxed = true)
    private val selection = TPQMigrationSelectionRepositoryImpl()
    private val entry = mockk<TPQMigrationEntry>(relaxed = true)
    private val vm = TPQMigrationAnnouncementVM(router, selection, entry)

    @Test
    fun listsTheFourPoints() {
        assertEquals(4, vm.state.value.points.size)
    }

    @Test
    fun notNowClosesTheSheetAndDismissesTheHomeBannerForGood() {
        vm.state.value.notNowButton
            .onClick()

        verify(exactly = 1) { router.back() }
        verify(exactly = 1) { entry.onAnnouncementDismissed() }
        verify(exactly = 0) { router.replace(TPQMigrationSelectFundsArgs) }
    }

    @Test
    fun closingTheSheetAnyOtherWayKeepsTheBanner() {
        vm.state.value.back
            .onBack()

        verify(exactly = 1) { router.back() }
        verify(exactly = 0) { entry.onAnnouncementDismissed() }
    }

    @Test
    fun moveFundsReplacesTheSheetWithSelectFundsOnTheDefaultSelection() {
        selection.onShieldedToggled()

        vm.state.value.moveFundsButton
            .onClick()

        verify(exactly = 1) { router.replace(TPQMigrationSelectFundsArgs) }
        assertEquals(false, selection.selection.value.includeShielded)
    }
}
