package co.electriccoin.zcash.ui.screen.taxexport

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.zodlAccount
import co.electriccoin.zcash.ui.common.usecase.ExportTaxResult
import co.electriccoin.zcash.ui.common.usecase.ExportTaxUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationState
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class TaxExportViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val exportTax = mockk<ExportTaxUseCase>(relaxUnitFun = true)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun aCompleteExportShowsNoSheet() =
        runTest(dispatcher) {
            val vm = startedVm(ExportTaxResult.EXPORTED)

            clickExport(vm)

            coVerify(exactly = 1) { exportTax() }
            assertNull(vm.state.value.missingDetailsSheet)
        }

    @Test
    fun missingDetailsShowTheSheet() =
        runTest(dispatcher) {
            val sheet = shownSheet(startedVm(ExportTaxResult.DETAILS_MISSING))

            assertEquals(stringRes(R.string.taxExport_missingDetails_title), sheet.title)
            assertEquals(stringRes(R.string.taxExport_missingDetails_message), sheet.message)
            assertEquals(stringRes(R.string.taxExport_missingDetails_exportAnyway), sheet.primaryAction.text)
            assertEquals(ButtonStyle.DESTRUCTIVE1, sheet.primaryAction.style)
            assertEquals(stringRes(R.string.general_cancel), sheet.secondaryAction?.text)
            assertEquals(ButtonStyle.PRIMARY, sheet.secondaryAction?.style)
            coVerify(exactly = 0) { exportTax.exportAnyway() }
        }

    @Test
    fun exportAnywayHidesTheSheetAndExportsOnce() =
        runTest(dispatcher) {
            val vm = startedVm(ExportTaxResult.DETAILS_MISSING)
            val sheet = shownSheet(vm)

            sheet.primaryAction.onClick()
            sheet.primaryAction.onClick()
            advanceUntilIdle()

            assertNull(vm.state.value.missingDetailsSheet)
            coVerify(exactly = 1) { exportTax.exportAnyway() }
        }

    @Test
    fun cancelOnlyHidesTheSheet() = assertOnlyHidesTheSheet { assertNotNull(it.secondaryAction).onClick() }

    @Test
    fun backOnlyHidesTheSheet() = assertOnlyHidesTheSheet { it.back.onBack() }

    private fun assertOnlyHidesTheSheet(dismiss: (ZashiConfirmationState) -> Unit) =
        runTest(dispatcher) {
            val vm = startedVm(ExportTaxResult.DETAILS_MISSING)

            dismiss(shownSheet(vm))
            advanceUntilIdle()

            assertNull(vm.state.value.missingDetailsSheet)
            coVerify(exactly = 0) { exportTax.exportAnyway() }
            coVerify(exactly = 1) { exportTax() }
        }

    private fun TestScope.shownSheet(vm: TaxExportViewModel): ZashiConfirmationState {
        clickExport(vm)
        return assertNotNull(vm.state.value.missingDetailsSheet)
    }

    private fun TestScope.clickExport(vm: TaxExportViewModel) {
        vm.state.value.exportButton
            .onClick()
        advanceUntilIdle()
    }

    private fun TestScope.startedVm(result: ExportTaxResult): TaxExportViewModel {
        coEvery { exportTax() } returns result
        val vm =
            TaxExportViewModel(
                getSelectedWalletAccount =
                    mockk<GetSelectedWalletAccountUseCase> {
                        every { observe() } returns MutableStateFlow<WalletAccount?>(zodlAccount())
                    },
                exportTax = exportTax,
                navigationRouter = mockk(relaxed = true),
            )
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        return vm
    }
}
