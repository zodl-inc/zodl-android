package co.electriccoin.zcash.ui.screen.tpqmigration.help

import co.electriccoin.zcash.ui.NavigationRouter
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals

class TPQMigrationHelpVMTest {
    private val router = mockk<NavigationRouter>(relaxed = true)
    private val vm = TPQMigrationHelpVM(router)

    @Test
    fun listsTheFourPoints() {
        assertEquals(4, vm.state.value.points.size)
    }

    @Test
    fun gotItClosesTheSheet() {
        vm.state.value.gotItButton
            .onClick()

        verify(exactly = 1) { router.back() }
    }
}
