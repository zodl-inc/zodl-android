package co.electriccoin.zcash.ui.screen.addressbook

import co.electriccoin.zcash.ui.common.usecase.GetABContactsUseCase
import co.electriccoin.zcash.ui.common.usecase.NavigateToScanGenericAddressUseCase
import co.electriccoin.zcash.ui.common.usecase.ScanResult
import co.electriccoin.zcash.ui.screen.contact.AddGenericABContactArgs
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
class AddressBookVMScanTest {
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

            verify(exactly = 1) { navigateToScanAddress.replaceScanner(AddGenericABContactArgs(address = ADDRESS)) }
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
        AddressBookVM(
            getAddressBookContacts =
                mockk<GetABContactsUseCase> { every { observe(zcashContactsOnly = false) } returns flowOf(null) },
            navigationRouter = mockk(relaxed = true),
            navigateToScanGenericAddressUseCase = navigateToScanAddress
        )
}

private const val ADDRESS = "scanned-address"
