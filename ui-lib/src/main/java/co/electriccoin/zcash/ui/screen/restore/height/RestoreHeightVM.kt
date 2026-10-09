package co.electriccoin.zcash.ui.screen.restore.height

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.VersionInfo
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.component.NumberTextFieldInnerState
import co.electriccoin.zcash.ui.design.component.NumberTextFieldState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.common.BlockHeightState
import co.electriccoin.zcash.ui.screen.restore.date.RestoreDateArgs
import co.electriccoin.zcash.ui.screen.restore.info.SeedInfo
import co.electriccoin.zcash.ui.screen.restore.tor.RestoreTorArgs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

class RestoreHeightVM(
    private val restoreHeight: RestoreHeight,
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val blockHeightText = MutableStateFlow(NumberTextFieldInnerState())

    val state: StateFlow<BlockHeightState> =
        blockHeightText
            .map { text ->
                createState(text)
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
                initialValue = createState(blockHeightText.value)
            )

    private fun createState(blockHeight: NumberTextFieldInnerState): BlockHeightState {
        val isHigherThanSaplingActivationHeight =
            blockHeight
                .amount
                ?.let {
                    it.toLong() >= VersionInfo.NETWORK.saplingActivationHeight.value
                }
                ?: false
        val isValid = !blockHeight.innerTextFieldState.value.isEmpty() && isHigherThanSaplingActivationHeight

        return BlockHeightState(
            title = stringRes(R.string.root_existingWallet_restore),
            logo = null,
            back = predictiveBack,
            dialogButton =
                IconButtonState(
                    icon = R.drawable.ic_help,
                    onClick = ::onInfoButtonClick,
                ),
            primaryButton =
                ButtonState(
                    stringRes(R.string.root_existingWallet_restore),
                    onClick = ::onRestoreClick,
                    isEnabled = isValid,
                    hapticFeedbackType = HapticFeedbackType.Confirm
                ),
            primaryButtonTestTag = RestoreHeightTags.RESTORE_BTN,
            blockHeightFieldTestTag = RestoreHeightTags.BLOCK_HEIGHT_FIELD,
            secondaryButton =
                ButtonState(
                    stringRes(R.string.restoreWallet_birthday_estimate),
                    onClick = ::onEstimateClick
                ),
            blockHeight = NumberTextFieldState(innerState = blockHeight, onValueChange = ::onValueChanged)
        )
    }

    private fun onEstimateClick() = navigationRouter.forward(RestoreDateArgs(seed = restoreHeight.seed))

    private fun onRestoreClick() {
        navigationRouter.forward(
            RestoreTorArgs(
                seed = restoreHeight.seed.trim(),
                blockHeight = blockHeightText.value.amount?.toLong() ?: return
            )
        )
    }

    private fun onBack() = navigationRouter.back()

    private fun onInfoButtonClick() = navigationRouter.forward(SeedInfo)

    private fun onValueChanged(state: NumberTextFieldInnerState) = blockHeightText.update { state }
}
