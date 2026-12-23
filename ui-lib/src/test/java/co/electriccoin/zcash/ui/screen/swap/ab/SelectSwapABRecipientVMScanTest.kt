package co.electriccoin.zcash.ui.screen.swap.ab

import co.electriccoin.zcash.ui.common.usecase.GetABSwapContactsUseCase
import co.electriccoin.zcash.ui.common.usecase.NavigateToScanGenericAddressUseCase
import co.electriccoin.zcash.ui.common.usecase.ScanResult
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/**
 * A scanned address opens the new contact form in place of the scanner, and a cancelled scan navigates nowhere.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SelectSwapABRecipientVMScanTest {
    private val navigateToScanAddress = mockk<NavigateToScanGenericAddressUseCase>(relaxed = true)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun aScannedAddressReplacesTheScannerWithTheNewContactForm() =
        runTest {
            coEvery { navigateToScanAddress() } returns ScanResult(address = ADDRESS, amount = null)

            vm()
                .state.value.scanButton
                .onClick()

            verify(exactly = 1) { navigateToScanAddress.replaceScanner(AddSwapABContactArgs(address = ADDRESS)) }
        }

    @Test
    fun aCancelledScanNavigatesNowhere() =
        runTest {
            coEvery { navigateToScanAddress() } returns null

            vm()
                .state.value.scanButton
                .onClick()

            verify(exactly = 0) { navigateToScanAddress.replaceScanner(any()) }
        }

    private fun vm() =
        SelectSwapABRecipientVM(
            getAddressBookSwapContacts =
                mockk<GetABSwapContactsUseCase> { every { observe() } returns flowOf(null) },
            args = SelectABSwapRecipientArgs(),
            navigateToSelectSwapRecipient = mockk(relaxed = true),
            navigationRouter = mockk(relaxed = true),
            navigateToScanAddress = navigateToScanAddress
        )
}

private const val ADDRESS = "scanned-address"
