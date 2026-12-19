package co.electriccoin.zcash.ui.screen.scan

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.gift.FakeGiftNavigator
import co.electriccoin.zcash.ui.common.gift.RecordingNavigationRouter
import co.electriccoin.zcash.ui.common.model.CrossPayParseResult
import co.electriccoin.zcash.ui.common.model.CrossPayRequestParser
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.usecase.NavigateToScanGenericAddressUseCase
import co.electriccoin.zcash.ui.common.usecase.OnAddressScannedUseCase
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase.Zip321ParseUriValidation
import co.electriccoin.zcash.ui.screen.contact.AddZashiABContactArgs
import co.electriccoin.zcash.ui.screen.error.ErrorDialog
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.reflect.KClass
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A prompt that opens over a scanner while a result is handled drops the navigation of that result. The frames under
 * the prompt repeat nothing, and once it closes the address scanner takes the next frame, while the generic scanner,
 * whose caller already has the result, finishes the navigation it owes instead of scanning again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScanUnderPromptTest {
    private lateinit var dispatcher: TestDispatcher

    private val router = RecordingNavigationRouter().apply { routeOnTop = ErrorDialog::class }

    private val giftNavigator = FakeGiftNavigator()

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
    fun theAddressScannerTakesTheNextFrameOnceThePromptCloses() =
        runTest(dispatcher) {
            val vm = addressScanner()

            repeat(3) { scan { vm.onScanned(ADDRESS) } }
            assertTrue(router.replacedRoutes.isEmpty())
            coVerify(exactly = 1) { parseZip321(any()) }

            closePrompt(ScanArgs::class)
            repeat(2) { scan { vm.onScanned(ADDRESS) } }

            assertEquals(listOf<Any>(AddZashiABContactArgs(ADDRESS)), router.replacedRoutes)
        }

    @Test
    fun theAddressScannerTakesAGiftLinkAgainOnceThePromptCloses() =
        runTest(dispatcher) {
            val vm = addressScanner()
            giftNavigator.isNavigationDropped = true

            scan { vm.onScanned(GIFT_LINK) }
            giftNavigator.isNavigationDropped = false
            scan { vm.onScanned(GIFT_LINK) }
            assertTrue(giftNavigator.redeemedLinks.isEmpty())

            closePrompt(ScanArgs::class)
            repeat(2) { scan { vm.onScanned(GIFT_LINK) } }

            assertEquals(listOf(GIFT_LINK), giftNavigator.redeemedLinks)
        }

    @Test
    fun theGenericScannerClosesOnceThePromptClosesAndDeliversOneResult() =
        runTest(dispatcher) {
            val (vm, results) = genericScanner { closeScanner() }

            repeat(3) { scan { vm.onScanned(ADDRESS) } }
            assertEquals(0, router.backCount)

            closePrompt(ScanGenericAddressArgs::class)
            closePrompt(ScanGenericAddressArgs::class)

            assertEquals(1, router.backCount)
            assertEquals(listOf<String?>(ADDRESS), results)
        }

    @Test
    fun theGenericScannerIsReplacedOnceThePromptCloses() =
        runTest(dispatcher) {
            val (vm, _) = genericScanner { replaceScanner(SwapArgs) }

            scan { vm.onScanned(ADDRESS) }
            assertTrue(router.replacedRoutes.isEmpty())

            closePrompt(ScanGenericAddressArgs::class)

            assertEquals(listOf<Any>(SwapArgs), router.replacedRoutes)
        }

    @Test
    fun theGenericScannerOpensTheRedeemFlowOnceThePromptCloses() =
        runTest(dispatcher) {
            val (vm, results) = genericScanner {}
            giftNavigator.isNavigationDropped = true

            scan { vm.onScanned(GIFT_LINK) }
            giftNavigator.isNavigationDropped = false
            assertTrue(giftNavigator.redeemedLinks.isEmpty())

            closePrompt(ScanGenericAddressArgs::class)

            assertEquals(listOf(GIFT_LINK), giftNavigator.redeemedLinks)
            assertEquals(listOf<String?>(null), results)
        }

    /** A navigation owed by a scanner that was left must not close the next one. */
    @Test
    fun aNewScannerOwesNothingOfTheOldOne() =
        runTest(dispatcher) {
            val navigateToScanAddress = NavigateToScanGenericAddressUseCase(router)
            navigateToScanAddress.closeScanner()
            backgroundScope.launch { navigateToScanAddress() }
            runCurrent()
            router.routeOnTop = ScanGenericAddressArgs::class

            navigateToScanAddress.retryDroppedNavigation()

            assertEquals(0, router.backCount)
        }

    private fun addressScanner(): ScanZashiAddressVM {
        val wallet = mockk<Synchronizer> { coEvery { validateAddress(any()) } returns AddressType.Unified }
        val synchronizerProvider = mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns wallet }
        return ScanZashiAddressVM(
            args = ScanArgs(ScanFlow.ADDRESS_BOOK),
            synchronizerProvider = synchronizerProvider,
            zip321ParseUriValidationUseCase = parseZip321,
            onAddressScanned = OnAddressScannedUseCase(router, mockk(), mockk(), synchronizerProvider),
            zip321Scanned = mockk(),
            giftNavigator = giftNavigator,
            navigationRouter = router,
        )
    }

    /** The scanner and the results its caller got, which runs [onResult] after a scanned one. */
    private fun TestScope.genericScanner(
        onResult: NavigateToScanGenericAddressUseCase.() -> Unit
    ): Pair<ScanGenericAddressVM, List<String?>> {
        val navigateToScanAddress = NavigateToScanGenericAddressUseCase(router)
        val results = mutableListOf<String?>()
        backgroundScope.launch {
            val result = navigateToScanAddress()
            results += result?.address
            if (result != null) navigateToScanAddress.onResult()
        }
        runCurrent()
        val vm =
            ScanGenericAddressVM(
                args = assertIs<ScanGenericAddressArgs>(router.forwardedRoutes.single()),
                parseZip321 = parseZip321,
                navigateToScanAddress = navigateToScanAddress,
                giftNavigator = giftNavigator,
                navigationRouter = router,
            )
        runCurrent()
        return vm to results
    }

    private fun TestScope.scan(onFrame: () -> Unit) {
        onFrame()
        runCurrent()
    }

    private fun TestScope.closePrompt(scanner: KClass<*>) {
        router.routeOnTop = scanner
        router.routesLeft.tryEmit(setOf("prompt"))
        runCurrent()
    }
}

private const val ADDRESS = "zs1address"
private const val GIFT_LINK = "https://gift.zodl.com/#v=1&key=zgift1test&height=3100000"
