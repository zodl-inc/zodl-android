package co.electriccoin.zcash.ui.screen.scan

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import co.electriccoin.zcash.ui.common.model.CrossPayParseResult
import co.electriccoin.zcash.ui.common.model.CrossPayRequestParser
import co.electriccoin.zcash.ui.common.repository.GiftCardLinkStoreImpl
import co.electriccoin.zcash.ui.common.usecase.NavigateToScanGenericAddressUseCase
import co.electriccoin.zcash.ui.common.usecase.ScanResult
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase.Zip321ParseUriValidation
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.screen.redeemgift.RecordingNavigationRouter
import co.electriccoin.zcash.ui.screen.redeemgift.navigateToRedeemGiftCard
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * The generic address scanner leaves by a plain pop, so that the back gesture can preview the screen below, and
 * resolves a scan that is still pending as cancelled once the scanner is cleared, so that its caller never waits
 * forever.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScanGenericAddressVMBackTest {
    private lateinit var dispatcher: TestDispatcher

    private val router = RecordingNavigationRouter()

    private val parseZip321 =
        mockk<Zip321ParseUriValidationUseCase> {
            coEvery { this@mockk.invoke(any()) } returns Zip321ParseUriValidation.Invalid
        }

    @BeforeTest
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        mockkObject(CrossPayRequestParser)
        coEvery { CrossPayRequestParser.parse(any()) } returns CrossPayParseResult.NotAPaymentRequest
    }

    @AfterTest
    fun tearDown() {
        unmockkObject(CrossPayRequestParser)
        Dispatchers.resetMain()
    }

    @Test
    fun backIsAPlainPopThatDoesNotResolveTheScanByItself() =
        runTest(dispatcher) {
            val env = Env(this)

            assertIs<BackNavigation.PredictiveBack>(env.vm.back).onBack()
            runCurrent()

            assertEquals(1, router.backCount)
            assertEquals(true, env.scan.isActive)
        }

    @Test
    fun clearingTheScannerWithoutAResultResolvesTheScanAsCancelled() =
        runTest(dispatcher) {
            val env = Env(this)

            env.clear()
            runCurrent()

            assertNull(env.scan.await())
        }

    @Test
    fun clearingTheScannerAfterAScanKeepsTheScannedAddress() =
        runTest(dispatcher) {
            val env = Env(this)

            env.vm.onScanned(ADDRESS)
            advanceUntilIdle()
            env.clear()
            runCurrent()

            assertEquals(ADDRESS, env.scan.await()?.address)
        }

    private inner class Env(
        scope: TestScope,
    ) {
        private val navigateToScanAddress = NavigateToScanGenericAddressUseCase(router)

        val scan: Deferred<ScanResult?> =
            scope.backgroundScope.async { navigateToScanAddress() }

        val vm: ScanGenericAddressVM

        private val viewModelStore = ViewModelStore()

        init {
            scope.runCurrent()
            vm =
                ScanGenericAddressVM(
                    args = assertIs<ScanGenericAddressArgs>(router.forwardedRoutes.single()),
                    parseZip321 = parseZip321,
                    navigateToScanAddress = navigateToScanAddress,
                    navigateToRedeemGiftCard = navigateToRedeemGiftCard(GiftCardLinkStoreImpl(), router),
                    navigationRouter = router,
                )
            ViewModelProvider.create(viewModelStore, viewModelFactory { initializer { vm } })[
                ScanGenericAddressVM::class
            ]
        }

        /** Clears the scanner as the back stack does once its entry is popped. */
        fun clear() = viewModelStore.clear()
    }

    private companion object {
        const val ADDRESS = "zs1address"
    }
}
