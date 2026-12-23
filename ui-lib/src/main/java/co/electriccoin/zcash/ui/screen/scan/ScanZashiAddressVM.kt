package co.electriccoin.zcash.ui.screen.scan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.awaitUncovered
import co.electriccoin.zcash.ui.common.gift.GiftNavigator
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.usecase.OnAddressScannedUseCase
import co.electriccoin.zcash.ui.common.usecase.OnZip321ScannedUseCase
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase.Zip321ParseUriValidation
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class ScanZashiAddressVM(
    private val args: ScanArgs,
    private val synchronizerProvider: SynchronizerProvider,
    private val zip321ParseUriValidationUseCase: Zip321ParseUriValidationUseCase,
    private val onAddressScanned: OnAddressScannedUseCase,
    private val zip321Scanned: OnZip321ScannedUseCase,
    private val giftNavigator: GiftNavigator,
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    val state = MutableStateFlow(ScanValidationState.NONE)

    private val mutex = Mutex()

    private var hasBeenScannedSuccessfully = false

    fun onScanned(result: String) = viewModelScope.launch { handle(result) }

    /**
     * Gift card links are handled first and open the redeem flow: a link carries a spending secret, so it must never
     * reach the ZIP-321 or address parsers, nor their logging.
     */
    private suspend fun handle(result: String, isRetry: Boolean = false) =
        mutex.withLock {
            if (isRetry) hasBeenScannedSuccessfully = false
            if (!hasBeenScannedSuccessfully) {
                if (giftNavigator.isGiftCardLink(result)) {
                    onGiftCardScanned(result)
                    return@withLock
                }
                runCatching {
                    val zip321ValidationResult = zip321ParseUriValidationUseCase(result)
                    val addressValidationResult = synchronizerProvider.getSynchronizer().validateAddress(result)

                    when {
                        zip321ValidationResult is Zip321ParseUriValidation.Valid -> {
                            onZip321Scanned(zip321ValidationResult, retryIfDropped(result))
                        }

                        zip321ValidationResult is Zip321ParseUriValidation.SingleAddress -> {
                            onZip321SingleAddressScanned(zip321ValidationResult, retryIfDropped(result))
                        }

                        zip321ValidationResult is Zip321ParseUriValidation.MultiplePayments -> {
                            onScanRejected(ScanValidationState.MULTIPLE_PAYMENTS)
                        }

                        addressValidationResult is AddressType.Valid -> {
                            onAddressScanned(result, addressValidationResult, retryIfDropped(result))
                        }

                        else -> {
                            onScanRejected(ScanValidationState.INVALID)
                        }
                    }
                }
            }
        }

    private fun onGiftCardScanned(link: String) {
        state.update { ScanValidationState.VALID }
        hasBeenScannedSuccessfully = true
        giftNavigator.replaceWithRedeem(ScanArgs::class, link.trim(), retryIfDropped(link))
    }

    /**
     * The callback for a navigation that a prompt over the scanner dropped: [result] is handled again once the prompt
     * closes, because the camera does not report a code that stays in view twice. The callback ends up in the router,
     * which outlives this screen, so [result], possibly a spending secret, is held by the waiting coroutine alone.
     */
    private fun retryIfDropped(result: String): () -> Unit {
        val dropped = Job()
        viewModelScope.launch {
            dropped.join()
            navigationRouter.awaitUncovered(ScanArgs::class)
            handle(result, isRetry = true)
        }
        return { dropped.complete() }
    }

    private fun onScanRejected(validation: ScanValidationState) {
        hasBeenScannedSuccessfully = false
        state.update { validation }
    }

    private suspend fun onAddressScanned(
        result: String,
        addressValidationResult: AddressType,
        onDropped: () -> Unit
    ) {
        state.update { ScanValidationState.VALID }
        onAddressScanned(result, addressValidationResult, args, onDropped)
        hasBeenScannedSuccessfully = true
    }

    private suspend fun onZip321SingleAddressScanned(
        zip321ValidationResult: Zip321ParseUriValidation.SingleAddress,
        onDropped: () -> Unit
    ) {
        val singleAddressValidation =
            synchronizerProvider
                .getSynchronizer()
                .validateAddress(zip321ValidationResult.address)
        if (singleAddressValidation is AddressType.Invalid) {
            state.update { ScanValidationState.INVALID }
        } else {
            state.update { ScanValidationState.VALID }
            onAddressScanned(zip321ValidationResult.address, singleAddressValidation, args, onDropped)
        }
        hasBeenScannedSuccessfully = true
    }

    private suspend fun onZip321Scanned(
        zip321ValidationResult: Zip321ParseUriValidation.Valid,
        onDropped: () -> Unit
    ) {
        state.update { ScanValidationState.VALID }
        zip321Scanned(zip321ValidationResult, args, onDropped)
        hasBeenScannedSuccessfully = true
    }

    fun onScannedError() =
        viewModelScope.launch {
            mutex.withLock {
                if (!hasBeenScannedSuccessfully) {
                    state.update { ScanValidationState.INVALID }
                }
            }
        }

    fun onImageScanned(result: ImageToQrCodeResult) =
        viewModelScope.launch {
            mutex.withLock {
                if (!hasBeenScannedSuccessfully) {
                    when (result) {
                        is ImageToQrCodeResult.SingleCode -> {
                            onScanned(result.text)
                        }

                        ImageToQrCodeResult.MultipleCodes -> {
                            hasBeenScannedSuccessfully = false
                            state.update { ScanValidationState.SEVERAL_CODES_FOUND }
                        }

                        ImageToQrCodeResult.NoCode -> {
                            hasBeenScannedSuccessfully = false
                            state.update { ScanValidationState.INVALID_IMAGE }
                        }
                    }
                }
            }
        }
}
