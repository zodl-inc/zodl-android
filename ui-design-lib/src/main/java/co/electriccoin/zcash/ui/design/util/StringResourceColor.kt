package co.electriccoin.zcash.ui.design.util

import androidx.compose.runtime.Composable
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.util.StringResourceColor.HINT_ERROR
import co.electriccoin.zcash.ui.design.util.StringResourceColor.NEGATIVE
import co.electriccoin.zcash.ui.design.util.StringResourceColor.POSITIVE
import co.electriccoin.zcash.ui.design.util.StringResourceColor.PRIMARY
import co.electriccoin.zcash.ui.design.util.StringResourceColor.QUARTERNARY
import co.electriccoin.zcash.ui.design.util.StringResourceColor.TERTIARY
import co.electriccoin.zcash.ui.design.util.StringResourceColor.UTILITY_ERROR
import co.electriccoin.zcash.ui.design.util.StringResourceColor.UTILITY_WARNING
import co.electriccoin.zcash.ui.design.util.StringResourceColor.WARNING

enum class StringResourceColor {
    PRIMARY,
    TERTIARY,
    POSITIVE,
    NEGATIVE,

    /** The stronger error red of a failed Activity row title (ErrorRed 600 in light). */
    UTILITY_ERROR,
    HINT_ERROR,
    QUARTERNARY,
    WARNING,

    /** The lighter warning orange of an emphasised word (WarningYellow 600 in light). */
    UTILITY_WARNING
}

@Composable
fun StringResourceColor.getColor() =
    when (this) {
        PRIMARY -> ZashiColors.Text.textPrimary
        TERTIARY -> ZashiColors.Text.textTertiary
        POSITIVE -> ZashiColors.Utility.SuccessGreen.utilitySuccess700
        NEGATIVE -> ZashiColors.Text.textError
        UTILITY_ERROR -> ZashiColors.Utility.ErrorRed.utilityError600
        HINT_ERROR -> ZashiColors.Inputs.ErrorDefault.hint
        QUARTERNARY -> ZashiColors.Text.textQuaternary
        WARNING -> ZashiColors.Utility.WarningYellow.utilityOrange800
        UTILITY_WARNING -> ZashiColors.Utility.WarningYellow.utilityOrange600
    }
