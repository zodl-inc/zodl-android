package co.electriccoin.zcash.ui.screen.scan

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.fixture.WalletAddressFixture
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.GiftCardLinkStoreImpl
import co.electriccoin.zcash.ui.common.usecase.NavigateToScanGenericAddressUseCase
import co.electriccoin.zcash.ui.common.usecase.OnAddressScannedUseCase
import co.electriccoin.zcash.ui.common.usecase.OnZip321ScannedUseCase
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase
import co.electriccoin.zcash.ui.screen.redeemgift.RecordingNavigationRouter
import co.electriccoin.zcash.ui.screen.redeemgift.navigateToRedeemGiftCard
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A ZIP-321 request for more than one payment is refused by both address scanners, from the camera and from a gallery
 * image: the scanner shows why and keeps scanning, and nothing reaches the review, prefill or proposal pipeline.
 * The live ZIP-321 parser is used; only SDK address validation is mocked.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScanMultiplePaymentsTest {
    private lateinit var dispatcher: TestDispatcher

    private val router = RecordingNavigationRouter()

    private val navigateToRedeemGiftCard = navigateToRedeemGiftCard(GiftCardLinkStoreImpl(), router)

    private val sdkSynchronizer =
        mockk<Synchronizer> {
            coEvery { validateAddress(any()) } returns AddressType.Unified
        }

    private val synchronizerProvider =
        mockk<SynchronizerProvider> {
            coEvery { getSynchronizer() } returns sdkSynchronizer
        }

    private val parser = Zip321ParseUriValidationUseCase(synchronizerProvider)

    @BeforeTest
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun theZashiScannerRefusesAMultiPaymentRequestAndKeepsScanning() =
        runTest(dispatcher) {
            val onAddressScanned = mockk<OnAddressScannedUseCase>(relaxed = true)
            val onZip321Scanned = mockk<OnZip321ScannedUseCase>(relaxed = true)
            val vm =
                ScanZashiAddressVM(
                    args = ScanArgs(flow = ScanFlow.HOMEPAGE),
                    synchronizerProvider = synchronizerProvider,
                    zip321ParseUriValidationUseCase = parser,
                    onAddressScanned = onAddressScanned,
                    zip321Scanned = onZip321Scanned,
                    navigateToRedeemGiftCard = navigateToRedeemGiftCard,
                )

            for (uri in MULTI_PAYMENT_URIS) {
                vm.onScanned(uri).join()

                assertEquals(ScanValidationState.MULTIPLE_PAYMENTS, vm.state.value, uri)
            }
            coVerify(exactly = 0) { onZip321Scanned(any(), any()) }
            coVerify(exactly = 0) { onAddressScanned(any(), any(), any()) }

            vm.onScanned(SINGLE_PAYMENT_URI).join()

            assertEquals(ScanValidationState.VALID, vm.state.value)
            coVerify(exactly = 1) { onZip321Scanned(any(), any()) }
        }

    @Test
    fun theZashiScannerRefusesAMultiPaymentRequestFromAGalleryImage() =
        runTest(dispatcher) {
            val onAddressScanned = mockk<OnAddressScannedUseCase>(relaxed = true)
            val onZip321Scanned = mockk<OnZip321ScannedUseCase>(relaxed = true)
            val vm =
                ScanZashiAddressVM(
                    args = ScanArgs(flow = ScanFlow.SEND),
                    synchronizerProvider = synchronizerProvider,
                    zip321ParseUriValidationUseCase = parser,
                    onAddressScanned = onAddressScanned,
                    zip321Scanned = onZip321Scanned,
                    navigateToRedeemGiftCard = navigateToRedeemGiftCard,
                )

            vm.onImageScanned(ImageToQrCodeResult.SingleCode(MULTI_PAYMENT_URIS.first()))

            assertEquals(ScanValidationState.MULTIPLE_PAYMENTS, vm.awaitValidation())
            coVerify(exactly = 0) { onZip321Scanned(any(), any()) }
            coVerify(exactly = 0) { onAddressScanned(any(), any(), any()) }
        }

    @Test
    fun theGenericScannerRefusesAMultiPaymentRequestAndKeepsScanning() =
        runTest(dispatcher) {
            val navigateToScanAddress = mockk<NavigateToScanGenericAddressUseCase>(relaxed = true)
            val args = ScanGenericAddressArgs()
            val vm =
                ScanGenericAddressVM(
                    navigationRouter = mockk(relaxed = true),
                    args = args,
                    parseZip321 = parser,
                    navigateToScanAddress = navigateToScanAddress,
                    navigateToRedeemGiftCard = navigateToRedeemGiftCard,
                )

            for (uri in MULTI_PAYMENT_URIS) {
                vm.onScanned(uri).join()

                assertEquals(ScanValidationState.MULTIPLE_PAYMENTS, vm.state.value, uri)
            }
            coVerify(exactly = 0) { navigateToScanAddress.onScanned(any(), any(), any(), any()) }
            coVerify(exactly = 0) { navigateToScanAddress.onScanRedirected(any()) }

            vm.onScanned(SINGLE_PAYMENT_URI).join()

            assertEquals(ScanValidationState.VALID, vm.state.value)
            coVerify(exactly = 1) { navigateToScanAddress.onScanned(ADDRESS, BigDecimal("1"), args, null) }
        }

    @Test
    fun theGenericScannerRefusesAMultiPaymentRequestFromAGalleryImage() =
        runTest(dispatcher) {
            val navigateToScanAddress = mockk<NavigateToScanGenericAddressUseCase>(relaxed = true)
            val vm =
                ScanGenericAddressVM(
                    navigationRouter = mockk(relaxed = true),
                    args = ScanGenericAddressArgs(),
                    parseZip321 = parser,
                    navigateToScanAddress = navigateToScanAddress,
                    navigateToRedeemGiftCard = navigateToRedeemGiftCard,
                )

            vm.onImageScanned(ImageToQrCodeResult.SingleCode(MULTI_PAYMENT_URIS.first()))

            assertEquals(ScanValidationState.MULTIPLE_PAYMENTS, vm.awaitValidation())
            coVerify(exactly = 0) { navigateToScanAddress.onScanned(any(), any(), any(), any()) }
            coVerify(exactly = 0) { navigateToScanAddress.onScanRedirected(any()) }
        }

    /**
     * A gallery scan starts the camera-scan job itself without handing it back, and the parser leaves the test
     * dispatcher for [Dispatchers.Default], so the outcome is awaited on the state.
     */
    private suspend fun ScanZashiAddressVM.awaitValidation() = state.first { it != ScanValidationState.NONE }

    private suspend fun ScanGenericAddressVM.awaitValidation() = state.first { it != ScanValidationState.NONE }

    private companion object {
        val ADDRESS = WalletAddressFixture.UNIFIED_ADDRESS_STRING
        const val OTHER = "t1gXqfSSQt6WfpwyuCU3Wi7sSVZ66DYQ3Po"
        val SINGLE_PAYMENT_URI = "zcash:$ADDRESS?amount=1"
        val MULTI_PAYMENT_URIS =
            listOf(
                "zcash:$ADDRESS?amount=0.001&address.1=$OTHER&amount.1=10",
                "zcash:?address.3=$ADDRESS&amount.3=1&address.7=$OTHER&amount.7=2",
                "zcash:$ADDRESS?amount=1&address.1=$ADDRESS&amount.1=2"
            )
    }
}
