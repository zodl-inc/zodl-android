package co.electriccoin.zcash.ui.screen.home.disconnected

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.repository.ConnectionProblem
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatusRepository
import co.electriccoin.zcash.ui.common.usecase.GetSendInProgressUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTorOffOfferUseCase
import co.electriccoin.zcash.ui.common.usecase.IsTorEnabledUseCase
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.ifOnTop
import co.electriccoin.zcash.ui.screen.chooseserver.ChooseServerArgs
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The help sheet behind the disconnected banner. It starts with the problem of the tapped banner, follows
 * [WalletConnectionStatusRepository] while open and keeps the last problem once it clears, so it always has a state. An
 * offline phone gets the No Internet Connection help, a server that doesn't answer Can't Reach the Server, which offers
 * another server and, while Tor is on, to turn Tor off until it is turned on again in Settings. That rebuilds the
 * Synchronizer, so it is not offered while a transaction or a migration send is in progress, nor while
 * [GetTorOffOfferUseCase] says no.
 */
class WalletDisconnectedInfoVM(
    args: WalletDisconnectedInfo,
    walletConnectionStatusRepository: WalletConnectionStatusRepository,
    isTorEnabledUseCase: IsTorEnabledUseCase,
    private val navigationRouter: NavigationRouter,
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
    private val getSendInProgress: GetSendInProgressUseCase,
    private val getTorOffOffer: GetTorOffOfferUseCase,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val problem: StateFlow<ConnectionProblem> =
        walletConnectionStatusRepository.problem
            .filterNotNull()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue =
                    walletConnectionStatusRepository.problem.value
                        ?: if (args.isOffline) ConnectionProblem.OFFLINE else ConnectionProblem.SERVER_UNREACHABLE
            )

    val state: StateFlow<WalletDisconnectedInfoState> =
        combine(
            problem,
            isTorEnabledUseCase.observe(),
            getSendInProgress.observe(),
            getTorOffOffer.observe(),
        ) { problem, isTorEnabled, isSendInProgress, canOffer ->
            createState(problem, canTurnOffTor = isTorEnabled && !isSendInProgress && canOffer)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
            initialValue = createState(problem.value, canTurnOffTor = false)
        )

    private fun createState(
        problem: ConnectionProblem,
        canTurnOffTor: Boolean
    ) = when (problem) {
        ConnectionProblem.OFFLINE -> createOfflineState()
        ConnectionProblem.SERVER_UNREACHABLE -> createServerUnreachableState(canTurnOffTor)
    }

    private fun createOfflineState() =
        WalletDisconnectedInfoState(
            title = stringRes(R.string.smartBanner_content_disconnected_title),
            message = stringRes(R.string.smartBanner_help_diconnected_info),
            torMessage = null,
            primaryButton = okButton(),
            secondaryButton = null,
            back = predictiveBack,
        )

    private fun createServerUnreachableState(canTurnOffTor: Boolean) =
        WalletDisconnectedInfoState(
            title = stringRes(R.string.smartBanner_content_serverUnreachable_title),
            message = stringRes(R.string.smartBanner_help_serverUnreachable_info),
            torMessage = stringRes(R.string.smartBanner_help_serverUnreachable_tor).takeIf { canTurnOffTor },
            primaryButton =
                if (canTurnOffTor) {
                    ButtonState(
                        text = stringRes(R.string.smartBanner_help_serverUnreachable_turnOffTor),
                        onClick = ::onTurnOffTorClick
                    )
                } else {
                    okButton()
                },
            secondaryButton =
                ButtonState(
                    text = stringRes(R.string.sync_error_switch_server),
                    onClick = ::onSwitchServerClick
                ),
            back = predictiveBack,
        )

    private fun okButton() =
        ButtonState(
            text = stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok),
            onClick = ::onBack
        )

    private fun onBack() = navigationRouter.back()

    private fun onSwitchServerClick() = navigationRouter.forward(ChooseServerArgs)

    /**
     * Turns Tor off and closes this sheet. A send can begin or the network can fail just before the tap, and then it
     * does nothing. Storing can't be cancelled, because the sheet and this scope can be gone before it is done.
     */
    private fun onTurnOffTorClick() {
        viewModelScope.launch {
            if (getTorOffOffer() && !getSendInProgress()) {
                withContext(NonCancellable) { isTorEnabledStorageProvider.store(false) }
                navigationRouter.ifOnTop(WalletDisconnectedInfo::class, NavigationCommand.Back)
            }
        }
    }
}
