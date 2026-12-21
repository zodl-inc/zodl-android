package co.electriccoin.zcash.ui.screen.tpqmigration.editamount

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.TEST_MIN_MOVABLE
import co.electriccoin.zcash.ui.common.migration.MigrationNavigator
import co.electriccoin.zcash.ui.common.minMovableFrom
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.repository.SwapAssetsData
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.TPQMigrationSelectionRepositoryImpl
import co.electriccoin.zcash.ui.common.spendablePoolsOf
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Move to Ironwood on the Orchard warning of the Edit Amount drawer: the hand-over to the Orchard migration. */
@OptIn(ExperimentalCoroutinesApi::class)
class TPQMigrationEditAmountVMOrchardMigrationTest {
    private val router = mockk<NavigationRouter>(relaxed = true)
    private val migrationNavigator = mockk<MigrationNavigator>(relaxed = true)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    /** Default fake balances (Orchard 3.1 ZEC, Sapling 2.813 ZEC), so Orchard is the pool being edited. */
    private fun TestScope.vm(): TPQMigrationEditAmountVM {
        val vm =
            TPQMigrationEditAmountVM(
                router,
                TPQMigrationSelectionRepositoryImpl(),
                spendablePoolsOf(),
                mockk<ExchangeRateRepository> {
                    every { state } returns MutableStateFlow<ExchangeRateState>(ExchangeRateState.OptedOut)
                },
                mockk<SwapRepository>(relaxed = true) {
                    every { assets } returns MutableStateFlow(SwapAssetsData(zecAsset = null))
                },
                migrationNavigator,
                minMovableFrom(MutableStateFlow(TEST_MIN_MOVABLE))
            )
        backgroundScope.launch { vm.state.collect() }
        return vm
    }

    private fun TPQMigrationEditAmountVM.current() = assertNotNull(state.value)

    private fun TPQMigrationEditAmountVM.warning() = assertNotNull(current().warning)

    @Test
    fun theOrchardWarningOffersTheIronwoodMigration() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()

            assertEquals(
                stringRes(R.string.pqMigration_editAmount_moveToIronwood),
                assertNotNull(vm.warning().button).text
            )
            assertEquals(ButtonStyle.SECONDARY, assertNotNull(vm.warning().button).style)
        }

    @Test
    fun moveToIronwoodReplacesTheDrawerWithTheOrchardMigrationWithoutHidingItFirst() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()

            assertNotNull(vm.warning().button).onClick()

            coVerify(exactly = 1) { migrationNavigator.replaceWithOrchardMigration() }
            assertNotNull(vm.state.value)
            verify(exactly = 0) { router.back() }
        }

    @Test
    fun moveToIronwoodOpensTheOrchardMigrationOnceWhileItIsPendingAndBackCancelsIt() =
        runTest(UnconfinedTestDispatcher()) {
            var isCancelled = false
            coEvery { migrationNavigator.replaceWithOrchardMigration() } coAnswers {
                try {
                    awaitCancellation()
                } finally {
                    isCancelled = true
                }
            }
            val vm = vm()
            val moveToIronwood = assertNotNull(vm.warning().button).onClick

            moveToIronwood()
            moveToIronwood()

            coVerify(exactly = 1) { migrationNavigator.replaceWithOrchardMigration() }
            assertFalse(isCancelled)

            vm.current().back.onBack()

            assertTrue(isCancelled)
            verify(exactly = 1) { router.back() }
            coVerify(exactly = 1) { migrationNavigator.replaceWithOrchardMigration() }
        }

    /**
     * Done while Move to Ironwood still resolves would pop the drawer, and the replace that follows would then remove
     * Select Funds. The button shows progress until the navigation is sent.
     */
    @Test
    fun doneIsIgnoredWhileMoveToIronwoodResolvesAndItsButtonShowsProgress() =
        runTest(UnconfinedTestDispatcher()) {
            val resolved = CompletableDeferred<Unit>()
            coEvery { migrationNavigator.replaceWithOrchardMigration() } coAnswers { resolved.await() }
            val vm = vm()
            assertFalse(assertNotNull(vm.warning().button).isLoading)

            assertNotNull(vm.warning().button).onClick()
            assertTrue(assertNotNull(vm.warning().button).isLoading)
            vm.current().doneButton.onClick()

            verify(exactly = 0) { router.back() }

            resolved.complete(Unit)

            assertFalse(assertNotNull(vm.warning().button).isLoading)
            verify(exactly = 0) { router.back() }
        }
}
