package co.electriccoin.zcash.ui.screen.connectledger.verifyaddress

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.exception.LedgerException
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ledger.R
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.LedgerIssue
import co.electriccoin.zcash.ui.common.model.LedgerIssueContext
import co.electriccoin.zcash.ui.common.model.LedgerIssueKind
import co.electriccoin.zcash.ui.common.model.LedgerKeyNotFromDeviceException
import co.electriccoin.zcash.ui.common.model.LedgerPairingTimedOutException
import co.electriccoin.zcash.ui.common.repository.LedgerPendingPairing
import co.electriccoin.zcash.ui.common.usecase.CompleteLedgerPairingResult
import co.electriccoin.zcash.ui.common.usecase.CompleteLedgerPairingUseCase
import co.electriccoin.zcash.ui.common.usecase.VerifyLedgerAddressUseCase
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.connecthw.HWWalletEnrollment
import co.electriccoin.zcash.ui.screen.connecthw.neworactive.HWNewOrActiveArgs
import co.electriccoin.zcash.ui.screen.connectledger.common.LedgerErrorSheetState
import co.electriccoin.zcash.ui.screen.connectledger.common.LedgerIssueSheetBuilder
import co.electriccoin.zcash.ui.screen.connectledger.common.toEnrollmentIssue
import co.electriccoin.zcash.ui.screen.connectledger.connected.LedgerConnectedArgs
import co.electriccoin.zcash.ui.screen.connectledger.handshake.LedgerHandshakeArgs
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.util.SettingsUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Checks the address of the account a Ledger just exported (MOB-3000) before anything is stored.
 *
 * The screen shows the address derived from the exported viewing key, in full, and asks the device
 * to show its own. Once the device approves, the user still has to confirm that the address
 * appeared on the Ledger's own screen: a peer that is not the user's Ledger can approve the request
 * itself. Only then is the pairing stored ([CompleteLedgerPairingUseCase]) and the flow moves on, to
 * the birthday screens for a new account or to the connected screen for an account that is bound
 * again.
 *
 * Every way the check can end other than the device's OK plus the user's confirmation drops the
 * pairing, so nothing is imported or stored: a device holding another key, a rejection on the
 * device, a lost link, the enrollment time limit, the user saying the addresses did not match, and
 * leaving the screen. Try again then pairs the device again from a fresh export.
 */
@Suppress("TooManyFunctions")
class LedgerVerifyAddressVM(
    application: Application,
    private val verifyLedgerAddress: VerifyLedgerAddressUseCase,
    private val completeLedgerPairing: CompleteLedgerPairingUseCase,
    private val navigateToError: NavigateToErrorUseCase,
    private val navigationRouter: NavigationRouter,
) : AndroidViewModel(application) {
    private val backHandler = BackNavigation.BackHandler(::onBack)

    private val internalState = MutableStateFlow(LedgerVerifyAddressInternalState())

    private var checkJob: Job? = null

    private var completeJob: Job? = null

    val state: StateFlow<LedgerVerifyAddressState> =
        internalState
            .map { createState(it) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
                initialValue = createState(internalState.value)
            )

    init {
        startCheck()
    }

    override fun onCleared() {
        cancelCheck()
        super.onCleared()
    }

    private fun createState(internal: LedgerVerifyAddressInternalState): LedgerVerifyAddressState {
        val sheets = issueSheets(internal)
        val issue = internal.issue
        val isApproved = internal.phase == LedgerVerifyAddressPhase.APPROVED
        return LedgerVerifyAddressState(
            title = stringRes(R.string.ledger_verify_title),
            message = stringRes(R.string.ledger_verify_message),
            addressLabel = stringRes(R.string.ledger_verify_address_label),
            address = internal.address?.let { stringRes(it) },
            transparentAddressLabel = stringRes(R.string.ledger_verify_transparent_label),
            transparentAddress = internal.transparentAddress?.let { stringRes(it) },
            isWaitingForDevice = internal.phase == LedgerVerifyAddressPhase.WAITING_FOR_DEVICE,
            primaryButton =
                if (issue != null && sheets.hasAction(issue)) {
                    ButtonState(
                        text = sheets.actionText(issue),
                        onClick = sheets.action(issue),
                    )
                } else {
                    ButtonState(
                        text = stringRes(R.string.ledger_verify_confirm_cta),
                        isEnabled = isApproved && issue == null,
                        isLoading = internal.isCompleting,
                        onClick = ::onConfirmClick,
                    )
                },
            secondaryButton =
                if (issue == null && internal.address != null) {
                    ButtonState(
                        text = stringRes(R.string.ledger_verify_mismatch_cta),
                        style = ButtonStyle.SECONDARY,
                        isEnabled = !internal.isCompleting,
                        onClick = ::onMismatchClick,
                    )
                } else {
                    null
                },
            errorSheet = if (internal.isSheetShown && issue != null) sheets.sheet(issue) else null,
            permissionRequestNonce = internal.permissionRequestNonce,
            enableBluetoothRequestNonce = internal.enableBluetoothRequestNonce,
            back = backHandler,
        )
    }

    private fun issueSheets(internal: LedgerVerifyAddressInternalState) =
        LedgerIssueSheetBuilder(
            canRequestPermissionsAgain = internal.canRequestPermissionsAgain,
            onTryAgain = ::onTryAgain,
            onRequestPermissionsAgain = ::onRequestPermissionsAgainClick,
            onOpenSettings = ::onOpenSettingsClick,
            onEnableBluetooth = ::onEnableBluetoothClick,
            onClose = ::onBack,
            onDismiss = ::onSheetDismissed,
        )

    fun onPermissionsGranted() {
        val internal = internalState.value
        if (internal.phase == LedgerVerifyAddressPhase.PERMISSION ||
            internal.issue?.kind == LedgerIssueKind.PERMISSIONS
        ) {
            pairAgain()
        }
    }

    fun onPermissionsDenied(canRequestAgain: Boolean) {
        cancelCheck()
        verifyLedgerAddress.discard()
        internalState.update { it.copy(canRequestPermissionsAgain = canRequestAgain) }
        showIssue(LedgerIssue.permissions)
    }

    fun onBluetoothEnabled() = pairAgain()

    fun onBluetoothEnableDeclined() {
        internalState.update { it.copy(isSheetShown = it.issue != null) }
    }

    /**
     * Asks the device to show the address of the pairing waiting for its check. Without one, after
     * process death or once it was dropped, the flow goes back to the wallet root.
     */
    private fun startCheck() {
        if (checkJob?.isActive == true) return
        val pending = verifyLedgerAddress.pending()
        if (pending == null) {
            navigationRouter.backToRoot()
            return
        }
        internalState.update {
            it.copy(
                phase = LedgerVerifyAddressPhase.WAITING_FOR_DEVICE,
                issue = null,
                isSheetShown = false,
            )
        }
        checkJob = viewModelScope.launch { check(pending) }
    }

    /**
     * The expected address is shown before the device is asked, so the user has it to compare with
     * as soon as the device shows its own. The address the device replies with is never shown.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun check(pending: LedgerPendingPairing) {
        try {
            if (internalState.value.address == null) {
                val addresses = verifyLedgerAddress.expectedAddresses(pending)
                internalState.update {
                    it.copy(address = addresses.shielded, transparentAddress = addresses.transparent)
                }
            }
            verifyLedgerAddress.showOnDevice(pending)
            currentCoroutineContext().ensureActive()
            internalState.update { it.copy(phase = LedgerVerifyAddressPhase.APPROVED) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LedgerException.DeviceMismatch) {
            Twig.warn { "Ledger address check: the device does not hold the exported key: ${e.reason}" }
            showIssue(LedgerIssue.addressMismatch)
        } catch (e: LedgerKeyNotFromDeviceException) {
            Twig.warn { "Ledger address check: ${e.message}" }
            showIssue(LedgerIssue.addressMismatch)
        } catch (e: LedgerException.UserRejected) {
            Twig.warn { "Ledger address check: rejected on the device: ${e.reason}" }
            showIssue(LedgerIssue.addressRejected)
        } catch (e: LedgerPairingTimedOutException) {
            Twig.warn { "Ledger address check failed: ${e.javaClass.simpleName}" }
            showIssue(LedgerIssue.disconnectedDuringSetup)
        } catch (e: LedgerException) {
            showIssue(e.toEnrollmentIssue(LedgerIssueContext.ENROLLMENT))
        } catch (e: Exception) {
            internalState.update {
                it.copy(phase = LedgerVerifyAddressPhase.IDLE, issue = LedgerIssue.unknown, isSheetShown = false)
            }
            navigateToError(ErrorArgs.General(e))
        }
    }

    /**
     * The user confirmed that the Ledger's own screen showed the addresses. Only reachable once the
     * device approved it; the pairing is stored only now.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun onConfirmClick() {
        val internal = internalState.value
        if (internal.phase != LedgerVerifyAddressPhase.APPROVED || internal.issue != null) return
        if (completeJob?.isActive == true) return
        internalState.update { it.copy(isCompleting = true) }
        completeJob =
            viewModelScope.launch {
                try {
                    when (completeLedgerPairing()) {
                        CompleteLedgerPairingResult.ReadyToImport -> {
                            navigationRouter.replace(HWNewOrActiveArgs(HWWalletEnrollment.Ledger))
                        }

                        is CompleteLedgerPairingResult.Rebound -> {
                            navigationRouter.replace(LedgerConnectedArgs)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    verifyLedgerAddress.discard()
                    internalState.update { it.copy(isCompleting = false) }
                    navigateToError(ErrorArgs.General(e))
                }
            }
    }

    /**
     * The addresses on the Ledger's screen were not these, or the Ledger showed nothing: this is not
     * the user's Ledger, and the pairing is dropped.
     */
    private fun onMismatchClick() {
        cancelCheck()
        verifyLedgerAddress.discard()
        Twig.warn { "Ledger address check: the user reported a different address" }
        showIssue(LedgerIssue.addressMismatch)
    }

    /**
     * The failed check dropped the pairing; the device is paired again from a fresh export.
     */
    private fun onTryAgain() = pairAgain()

    private fun pairAgain() {
        cancelCheck()
        verifyLedgerAddress.discard()
        navigationRouter.replace(LedgerHandshakeArgs)
    }

    private fun onRequestPermissionsAgainClick() {
        internalState.update {
            it.copy(
                isSheetShown = false,
                phase = LedgerVerifyAddressPhase.PERMISSION,
                permissionRequestNonce = it.permissionRequestNonce + 1,
            )
        }
    }

    private fun onOpenSettingsClick() {
        internalState.update { it.copy(isSheetShown = false, phase = LedgerVerifyAddressPhase.PERMISSION) }
        getApplication<Application>().startActivity(
            SettingsUtil.newSettingsIntent(getApplication<Application>().packageName)
        )
    }

    private fun onEnableBluetoothClick() {
        internalState.update {
            it.copy(isSheetShown = false, enableBluetoothRequestNonce = it.enableBluetoothRequestNonce + 1)
        }
    }

    private fun onSheetDismissed() {
        internalState.update { it.copy(isSheetShown = false) }
    }

    /**
     * Leaving the check drops the pairing, so nothing unchecked can be imported later.
     */
    private fun onBack() {
        cancelCheck()
        verifyLedgerAddress.discard()
        navigationRouter.back()
    }

    private fun cancelCheck() {
        checkJob?.cancel()
        checkJob = null
    }

    private fun showIssue(issue: LedgerIssue) {
        internalState.update {
            it.copy(phase = LedgerVerifyAddressPhase.IDLE, issue = issue, isSheetShown = true)
        }
    }
}

private data class LedgerVerifyAddressInternalState(
    val phase: LedgerVerifyAddressPhase = LedgerVerifyAddressPhase.WAITING_FOR_DEVICE,
    val address: String? = null,
    val transparentAddress: String? = null,
    val issue: LedgerIssue? = null,
    val isSheetShown: Boolean = false,
    val isCompleting: Boolean = false,
    val canRequestPermissionsAgain: Boolean = false,
    val permissionRequestNonce: Int = 0,
    val enableBluetoothRequestNonce: Int = 0,
)

private enum class LedgerVerifyAddressPhase {
    PERMISSION,
    WAITING_FOR_DEVICE,
    APPROVED,
    IDLE,
}
