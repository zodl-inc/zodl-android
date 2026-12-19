package co.electriccoin.zcash.ui.screen.swap.ab

import androidx.navigation.NavBackStackEntry
import androidx.navigation.serialization.generateHashCode
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.usecase.GetABSwapContactsUseCase
import co.electriccoin.zcash.ui.common.usecase.NavigateToScanGenericAddressUseCase
import co.electriccoin.zcash.ui.screen.scan.ScanGenericAddressArgs
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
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
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * A scanned address opens the new contact form in place of the scanner. A result that arrives after the user already
 * left the scanner must not replace the recipient picker itself.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SelectSwapABRecipientVMScanTest {
    private val forwarded = slot<Any>()

    private val command = slot<(NavBackStackEntry?) -> NavigationCommand?>()

    private val router =
        mockk<NavigationRouter>(relaxed = true) {
            every { forward(capture(forwarded)) } returns Unit
            every { custom(capture(command)) } returns Unit
        }

    private val navigateToScanAddress = NavigateToScanGenericAddressUseCase(router)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun aScannedAddressReplacesOnlyTheScanner() =
        runTest {
            vm()
                .state.value.scanButton
                .onClick()
            navigateToScanAddress.onScanned(ADDRESS, amount = null, args = scannerArgs())

            assertEquals(
                NavigationCommand.Replace(listOf(AddSwapABContactArgs(address = ADDRESS))),
                command.captured(entryOf(SCANNER_ROUTE_ID))
            )
            assertNull(command.captured(entryOf(SCANNER_ROUTE_ID + 1)))
            verify(exactly = 0) { router.replace(*anyVararg()) }
        }

    @Test
    fun aCancelledScanNavigatesNowhere() =
        runTest {
            vm()
                .state.value.scanButton
                .onClick()
            navigateToScanAddress.onScanCancelled(scannerArgs())

            verify(exactly = 0) { router.custom(any()) }
            verify(exactly = 0) { router.replace(*anyVararg()) }
        }

    private fun scannerArgs() = assertIs<ScanGenericAddressArgs>(forwarded.captured)

    private fun entryOf(routeId: Int) = mockk<NavBackStackEntry> { every { destination.id } returns routeId }

    private fun vm() =
        SelectSwapABRecipientVM(
            getAddressBookSwapContacts =
                mockk<GetABSwapContactsUseCase> { every { observe() } returns flowOf(null) },
            args = SelectABSwapRecipientArgs(),
            navigateToSelectSwapRecipient = mockk(relaxed = true),
            navigationRouter = router,
            navigateToScanAddress = navigateToScanAddress
        )
}

private const val ADDRESS = "scanned-address"

private val SCANNER_ROUTE_ID = ScanGenericAddressArgs.serializer().generateHashCode()
