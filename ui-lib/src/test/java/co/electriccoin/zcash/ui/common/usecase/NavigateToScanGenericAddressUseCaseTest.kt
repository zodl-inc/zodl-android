package co.electriccoin.zcash.ui.common.usecase

import androidx.navigation.NavBackStackEntry
import androidx.navigation.serialization.generateHashCode
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.screen.scan.ScanGenericAddressArgs
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [NavigateToScanGenericAddressUseCase] navigates to the scanner and suspends until that screen
 * returns a scan result (address + optional amount) or is dismissed (resolving to null). Results
 * tagged with a different requestId are ignored.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NavigateToScanGenericAddressUseCaseTest {
    private val forwarded = mutableListOf<Any>()
    private val router =
        mockk<NavigationRouter>(relaxed = true) {
            every { forward(*anyVararg()) } answers {
                (args[0] as Array<*>).filterNotNull().forEach { forwarded.add(it) }
            }
        }
    private val useCase = NavigateToScanGenericAddressUseCase(router)

    @Test
    fun scanResolvesToAddressAndAmount() =
        runTest(UnconfinedTestDispatcher()) {
            val result = async { useCase() }
            val args = forwarded.single() as ScanGenericAddressArgs

            useCase.onScanned(address = "zs1address", amount = BigDecimal("1.5"), args = args)

            val scanResult = result.await()
            assertEquals("zs1address", scanResult?.address)
            assertEquals(0, BigDecimal("1.5").compareTo(scanResult?.amount))
        }

    @Test
    fun scanWithoutAmountResolvesToNullAmount() =
        runTest(UnconfinedTestDispatcher()) {
            val result = async { useCase() }
            val args = forwarded.single() as ScanGenericAddressArgs

            useCase.onScanned(address = "zs1address", amount = null, args = args)

            val scanResult = result.await()
            assertEquals("zs1address", scanResult?.address)
            assertNull(scanResult?.amount)
        }

    @Test
    fun cancellationResolvesToNullWithoutNavigating() =
        runTest(UnconfinedTestDispatcher()) {
            val result = async { useCase() }
            val args = forwarded.single() as ScanGenericAddressArgs

            useCase.onScanCancelled(args)

            assertNull(result.await())
            verify(exactly = 0) { router.back() }
        }

    @Test
    fun cancellationRightAfterAResultKeepsTheResult() =
        runTest {
            val result = async { useCase() }
            runCurrent()
            val args = forwarded.single() as ScanGenericAddressArgs

            useCase.onScanned(address = "zs1address", amount = null, args = args)
            useCase.onScanCancelled(args)

            assertEquals("zs1address", result.await()?.address)
        }

    @Test
    fun closeScannerPopsOnlyTheScannerOnTop() {
        val block = slot<(NavBackStackEntry?) -> NavigationCommand?>()
        every { router.custom(capture(block)) } returns Unit

        useCase.closeScanner()

        assertEquals(NavigationCommand.Back, block.captured(entryOf(SCANNER_ROUTE_ID)))
        assertNull(block.captured(entryOf(SWAP_FORM_ROUTE_ID)))
        assertNull(block.captured(null))
        verify(exactly = 0) { router.back() }
    }

    @Test
    fun replaceScannerReplacesOnlyTheScannerOnTop() {
        val block = slot<(NavBackStackEntry?) -> NavigationCommand?>()
        every { router.custom(capture(block)) } returns Unit

        useCase.replaceScanner(SwapArgs)

        assertEquals(NavigationCommand.Replace(listOf(SwapArgs)), block.captured(entryOf(SCANNER_ROUTE_ID)))
        assertNull(block.captured(entryOf(SWAP_FORM_ROUTE_ID)))
        assertNull(block.captured(null))
        verify(exactly = 0) { router.replace(*anyVararg()) }
    }

    @Test
    fun ignoresResultFromADifferentRequest() =
        runTest(UnconfinedTestDispatcher()) {
            val result = async { useCase() }
            val args = forwarded.single() as ScanGenericAddressArgs

            useCase.onScanned(address = "stale", amount = null, args = args.copy(requestId = "stale"))
            assertTrue(result.isActive)

            useCase.onScanned(address = "fresh", amount = null, args = args)
            assertEquals("fresh", result.await()?.address)
        }

    private fun entryOf(routeId: Int) = mockk<NavBackStackEntry> { every { destination.id } returns routeId }
}

private val SCANNER_ROUTE_ID = ScanGenericAddressArgs.serializer().generateHashCode()

private val SWAP_FORM_ROUTE_ID = SwapArgs.serializer().generateHashCode()
