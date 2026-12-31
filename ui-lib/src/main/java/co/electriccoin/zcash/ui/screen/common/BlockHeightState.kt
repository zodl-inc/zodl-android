package co.electriccoin.zcash.ui.screen.common

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.component.NumberTextFieldState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes

data class BlockHeightState(
    val title: StringResource?,
    val subtitle: StringResource = stringRes(R.string.recoveryPhraseDisplay_birthdayTitle),
    val message: StringResource = stringRes(R.string.walletBirthdayHeightSubtitle),
    val logo: Int?,
    val textFieldTitle: StringResource = stringRes(R.string.restoreWallet_birthday_title),
    val textFieldHint: StringResource = stringRes(R.string.restoreWallet_birthday_placeholder),
    val textFieldNote: StringResource = stringRes(R.string.restoreWallet_birthday_fieldInfo),
    val blockHeight: NumberTextFieldState,
    val primaryButton: ButtonState,
    val secondaryButton: ButtonState?,
    val dialogButton: IconButtonState?,
    val back: BackNavigation,
    val primaryButtonTestTag: String? = null,
    val blockHeightFieldTestTag: String? = null,
)
