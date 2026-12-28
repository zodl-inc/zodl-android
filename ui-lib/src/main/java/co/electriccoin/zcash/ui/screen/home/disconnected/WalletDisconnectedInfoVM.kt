package co.electriccoin.zcash.ui.screen.home.disconnected

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.repository.ConnectionProblem
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatusRepository
import co.electriccoin.zcash.ui.common.usecase.IsTorEnabledUseCase
import co.electriccoin.zcash.ui.common.usecase.OptInExchangeRateAndTorUseCase
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.chooseserver.ChooseServerArgs
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The help sheet behind the disconnected banner. It starts with the problem of the tapped banner, follows
 * [WalletConnectionStatusRepository] while open and keeps the last problem once it clears, so it always has a state. An
 * offline phone gets the No Internet Connection help, a server that doesn't answer Can't Reach the Server, which offers
 * another server and, while Tor is on, Turn Off Tor.
 */
class WalletDisconnectedInfoVM(
    args: WalletDisconnectedInfo,
    walletConnectionStatusRepository: WalletConnectionStatusRepository,
    isTorEnabledUseCase: IsTorEnabledUseCase,
    private val navigationRouter: NavigationRouter,
    private val optInExchangeRateAndTor: OptInExchangeRateAndTorUseCase,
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
        combine(problem, isTorEnabledUseCase.observe(), ::createState)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
                initialValue = createState(problem.value, isTorEnabled = false)
            )

    private fun createState(
        problem: ConnectionProblem,
        isTorEnabled: Boolean
    ) = when (problem) {
        ConnectionProblem.OFFLINE -> createOfflineState()
        ConnectionProblem.SERVER_UNREACHABLE -> createServerUnreachableState(isTorEnabled)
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

    private fun createServerUnreachableState(isTorEnabled: Boolean) =
        WalletDisconnectedInfoState(
            title = stringRes(R.string.smartBanner_content_serverUnreachable_title),
            message = stringRes(R.string.smartBanner_help_serverUnreachable_info),
            torMessage = stringRes(R.string.smartBanner_help_serverUnreachable_tor).takeIf { isTorEnabled },
            primaryButton =
                if (isTorEnabled) {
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

    /** Turns Tor off the way the Tor settings screen does, which also closes this sheet. */
    private fun onTurnOffTorClick() = viewModelScope.launch { optInExchangeRateAndTor(false) }
}
