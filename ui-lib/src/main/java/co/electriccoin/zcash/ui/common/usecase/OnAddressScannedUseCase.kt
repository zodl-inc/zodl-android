package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.ifOnTop
import co.electriccoin.zcash.ui.screen.contact.AddZashiABContactArgs
import co.electriccoin.zcash.ui.screen.scan.ScanArgs
import co.electriccoin.zcash.ui.screen.scan.ScanFlow.ADDRESS_BOOK
import co.electriccoin.zcash.ui.screen.scan.ScanFlow.HOMEPAGE
import co.electriccoin.zcash.ui.screen.scan.ScanFlow.SEND
import co.electriccoin.zcash.ui.screen.send.Send

class OnAddressScannedUseCase(
    private val navigationRouter: NavigationRouter,
    private val prefillSend: PrefillSendUseCase,
    private val rejectIfSelectedAccountCannotSpend: RejectIfSelectedAccountCannotSpendUseCase,
    private val synchronizerProvider: SynchronizerProvider,
) {
    /**
     * An address scanned from home opens the send form, so an account that cannot spend gets the
     * unsupported-operation error in place of the scanner instead. A PQ-only unified address opens it as
     * [cash.z.ecc.sdk.model.AddressType.TPQ], so the form applies the transparent rules to it.
     *
     * Navigates, and prefills the send form, only while the scanner is on top; otherwise it calls [onDropped].
     */
    suspend operator fun invoke(
        address: String,
        addressType: AddressType,
        scanArgs: ScanArgs,
        onDropped: () -> Unit = {}
    ) {
        require(addressType is AddressType.Valid)

        when (scanArgs.flow) {
            SEND -> {
                navigationRouter.ifOnTop(ScanArgs::class, onDropped) {
                    prefillSend.request(PrefillSendData.FromAddressScan(address = address))
                    NavigationCommand.Back
                }
            }

            ADDRESS_BOOK -> {
                replaceScanner(AddZashiABContactArgs(address), onDropped)
            }

            HOMEPAGE -> {
                if (rejectIfSelectedAccountCannotSpend { replaceScanner(it, onDropped) }) return
                replaceScanner(
                    Send(
                        address,
                        when (addressType) {
                            AddressType.Shielded -> cash.z.ecc.sdk.model.AddressType.UNIFIED
                            AddressType.Tex -> cash.z.ecc.sdk.model.AddressType.TEX
                            AddressType.Transparent -> cash.z.ecc.sdk.model.AddressType.TRANSPARENT
                            AddressType.Unified -> unifiedOrTPQ(address)
                            else -> cash.z.ecc.sdk.model.AddressType.UNIFIED
                        }
                    ),
                    onDropped
                )
            }
        }
    }

    private fun replaceScanner(route: Any, onDropped: () -> Unit) =
        navigationRouter.ifOnTop(ScanArgs::class, NavigationCommand.Replace(listOf(route)), onDropped)

    private suspend fun unifiedOrTPQ(address: String) =
        if (synchronizerProvider.getSynchronizer().isTPQAddress(address)) {
            cash.z.ecc.sdk.model.AddressType.TPQ
        } else {
            cash.z.ecc.sdk.model.AddressType.UNIFIED
        }
}
