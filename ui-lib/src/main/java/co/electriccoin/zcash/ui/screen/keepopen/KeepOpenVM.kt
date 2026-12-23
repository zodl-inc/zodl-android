package co.electriccoin.zcash.ui.screen.keepopen

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.ledger.LedgerNavigator
import co.electriccoin.zcash.ui.common.provider.IsKeepScreenOnDuringRestoreProvider
import co.electriccoin.zcash.ui.common.provider.KeepScreenOnSyncSessionProvider
import co.electriccoin.zcash.ui.common.viewonly.ViewOnlyContent
import co.electriccoin.zcash.ui.common.viewonly.ViewOnlyNavigator
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ZashiDisclaimerState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.common.KeepOpenState
import co.electriccoin.zcash.ui.screen.connectkeystone.connected.KeystoneConnectedArgs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class KeepOpenVM(
    application: Application,
    private val flow: KeepOpenFlow,
    private val isKeepScreenOnDuringRestoreProvider: IsKeepScreenOnDuringRestoreProvider,
    private val keepScreenOnSyncSessionProvider: KeepScreenOnSyncSessionProvider,
    private val navigationRouter: NavigationRouter,
    private val ledgerNavigator: LedgerNavigator,
    private val viewOnlyNavigator: ViewOnlyNavigator,
    private val viewOnlyContent: ViewOnlyContent,
) : AndroidViewModel(application) {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val isChecked = MutableStateFlow(true)

    val state =
        isChecked
            .map { createState(it) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
                initialValue = createState(true)
            )

    private fun createState(isChecked: Boolean) =
        when (flow) {
            KeepOpenFlow.RESTORE -> {
                KeepOpenState(
                    description = stringRes(R.string.smartBanner_help_restore_info),
                    subtitle = stringRes(R.string.keepZodlOpenSubtitleRestore),
                    disclaimer = getDisclaimer(R.string.keep_open_restore_warning),
                    checkboxLabel = stringRes(R.string.keepScreenOnRestoring),
                    isChecked = isChecked,
                    onCheckedChange = { onChecked() },
                    button =
                        ButtonState(
                            text = stringRes(co.electriccoin.zcash.ui.design.R.string.restoreInfo_gotIt),
                            onClick = ::onButtonClick,
                        ),
                    back = predictiveBack,
                )
            }

            KeepOpenFlow.RESYNC -> {
                KeepOpenState(
                    description = stringRes(R.string.keepZodlOpenInstructionsResyncing),
                    subtitle = stringRes(R.string.keepZodlOpenSubtitleResync),
                    disclaimer = getDisclaimer(R.string.keep_open_resync_warning),
                    checkboxLabel = stringRes(R.string.keepScreenOnResyncing),
                    isChecked = isChecked,
                    onCheckedChange = { onChecked() },
                    button =
                        ButtonState(
                            text = stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok),
                            onClick = ::onButtonClick,
                        ),
                    back = predictiveBack,
                )
            }

            KeepOpenFlow.KEYSTONE,
            KeepOpenFlow.LEDGER -> {
                KeepOpenState(
                    description = stringRes(R.string.keepZodlOpenInstructionsHWWallet),
                    subtitle = stringRes(R.string.keepZodlOpenSubtitleHWWallet),
                    disclaimer =
                        getDisclaimer(
                            if (flow == KeepOpenFlow.LEDGER) {
                                R.string.keep_open_hw_wallet_warning
                            } else {
                                R.string.keep_open_keystone_warning
                            }
                        ),
                    checkboxLabel = stringRes(R.string.keepScreenOnSyncing),
                    isChecked = isChecked,
                    onCheckedChange = { onChecked() },
                    button =
                        ButtonState(
                            text = stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok),
                            onClick = ::onButtonClick,
                        ),
                    buttonTestTag = KeepOpenTag.OK_BTN,
                    back = predictiveBack,
                )
            }

            KeepOpenFlow.VIEW_ONLY -> {
                KeepOpenState(
                    description = viewOnlyContent.keepOpenDescription,
                    subtitle = viewOnlyContent.keepOpenSubtitle,
                    disclaimer = ZashiDisclaimerState.warning(viewOnlyContent.keepOpenDisclaimer),
                    checkboxLabel = viewOnlyContent.keepOpenCheckboxLabel,
                    isChecked = isChecked,
                    onCheckedChange = { onChecked() },
                    button =
                        ButtonState(
                            text = stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok),
                            onClick = ::onButtonClick,
                        ),
                    buttonTestTag = KeepOpenTag.OK_BTN,
                    back = predictiveBack,
                )
            }
        }

    private fun getDisclaimer(value: Int) =
        ZashiDisclaimerState.warning(stringRes(value))

    private fun onChecked() {
        isChecked.update { !it }
    }

    private fun onBack() = navigationRouter.back()

    private fun onButtonClick() {
        val keepScreenOn = isChecked.value
        viewModelScope.launch {
            isKeepScreenOnDuringRestoreProvider.store(keepScreenOn)
            keepScreenOnSyncSessionProvider.store(keepScreenOn)
        }
        when (flow) {
            KeepOpenFlow.RESTORE, KeepOpenFlow.RESYNC -> navigationRouter.backToRoot()
            KeepOpenFlow.KEYSTONE -> navigationRouter.forward(KeystoneConnectedArgs)
            KeepOpenFlow.LEDGER -> ledgerNavigator.forwardToConnected()
            KeepOpenFlow.VIEW_ONLY -> viewOnlyNavigator.forwardToImported()
        }
    }
}
