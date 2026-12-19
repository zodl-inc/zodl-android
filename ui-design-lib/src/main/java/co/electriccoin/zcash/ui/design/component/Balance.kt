package co.electriccoin.zcash.ui.design.component

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.StringResource.Companion.NUMBER_FORMAT_LOCALE
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.TickerLocation
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.isBelowThreeDecimalPrecision
import co.electriccoin.zcash.ui.design.util.stringRes
import java.text.DecimalFormatSymbols

/**
 * This accepts string with balance and displays it in the UI component styled according to the design
 * requirements. The function displays the balance within two parts.
 *
 * @param balance complete balance
 * @param isHideBalances Flag referring about the balance being hidden or not
 * @param hiddenBalancePlaceholder String holding the placeholder for the hidden balance
 * @param textStyle Styles for the integer and floating part of the balance
 * @param textColor Optional color to modify the default font color from [textStyle]
 * @param modifier Modifier to modify the Text UI element as needed
 */
@Suppress("LongParameterList")
@Composable
fun StyledBalance(
    balance: Zatoshi,
    modifier: Modifier = Modifier,
    isHideBalances: Boolean = false,
    showDust: Boolean = true,
    hiddenBalancePlaceholder: String = stringResource(id = R.string.general_hideBalancesMost),
    textColor: Color = Color.Unspecified,
    textStyle: BalanceTextStyle = StyledBalanceDefaults.textStyles(),
) {
    val content =
        if (isHideBalances) {
            buildAnnotatedString {
                withStyle(
                    style = textStyle.mostSignificantPart.toSpanStyle()
                ) {
                    append(hiddenBalancePlaceholder)
                }
            }
        } else {
            val balanceSplit =
                splitBalance(
                    zatoshi = balance,
                    tickerLocation = if (showDust) TickerLocation.AFTER else TickerLocation.HIDDEN
                )

            buildAnnotatedString {
                withStyle(
                    style = textStyle.mostSignificantPart.toSpanStyle()
                ) {
                    append(balanceSplit.first)
                }
                if (showDust || balance.isBelowThreeDecimalPrecision()) {
                    withStyle(
                        style = textStyle.leastSignificantPart.toSpanStyle()
                    ) {
                        append(balanceSplit.second)
                    }
                }
            }
        }

    BalanceText(content = content, textColor = textColor, modifier = modifier)
}

/**
 * A balance the ViewModel formatted and styled, such as an amount dimmed in the label colour, drawn in the two parts
 * of [textStyle] like the [Zatoshi] overload. While [isHideBalances] the placeholder shows without the balance's own
 * style, so it never tells which balances are styled.
 */
@Composable
fun StyledBalance(
    balance: StyledStringResource,
    modifier: Modifier = Modifier,
    isHideBalances: Boolean = false,
    hiddenBalancePlaceholder: String = stringResource(id = R.string.general_hideBalancesMost),
    textStyle: BalanceTextStyle = StyledBalanceDefaults.textStyles(),
) {
    val content =
        if (isHideBalances) {
            buildAnnotatedString {
                withStyle(style = textStyle.mostSignificantPart.toSpanStyle()) {
                    append(hiddenBalancePlaceholder)
                }
            }
        } else {
            val text = balance.getValue()
            val cutPosition = cutPosition(text.text)
            buildAnnotatedString {
                withStyle(style = textStyle.mostSignificantPart.toSpanStyle()) {
                    append(text.subSequence(0, cutPosition))
                }
                withStyle(style = textStyle.leastSignificantPart.toSpanStyle()) {
                    append(text.subSequence(cutPosition, text.length))
                }
            }
        }

    BalanceText(content = content, textColor = Color.Unspecified, modifier = modifier)
}

@Composable
private fun BalanceText(
    content: AnnotatedString,
    textColor: Color,
    modifier: Modifier,
) {
    SelectionContainer {
        Text(
            text = content,
            color = textColor,
            maxLines = 1,
            modifier = Modifier.basicMarquee().then(modifier)
        )
    }
}

private const val CUT_POSITION_OFFSET = 4

@Composable
private fun splitBalance(
    zatoshi: Zatoshi,
    tickerLocation: TickerLocation
): Pair<String, String> {
    val balance = stringRes(zatoshi, tickerLocation).getValue()
    val cutPosition = cutPosition(balance)
    return Pair(balance.take(cutPosition), balance.substring(startIndex = cutPosition))
}

/** Where the least significant part of [balance] starts: three digits past the decimal separator, or its end. */
private fun cutPosition(balance: String): Int =
    balance
        .indexOf(
            startIndex = 0,
            char = DecimalFormatSymbols(NUMBER_FORMAT_LOCALE).decimalSeparator,
            ignoreCase = true
        ).let { separatorPosition ->
            if (separatorPosition + CUT_POSITION_OFFSET < balance.length) {
                separatorPosition + CUT_POSITION_OFFSET
            } else {
                balance.length
            }
        }

data class BalanceTextStyle(
    val mostSignificantPart: TextStyle,
    val leastSignificantPart: TextStyle
)

object StyledBalanceDefaults {
    /**
     * [fontWeight] applies to both parts and [leastSignificantColor] to the least significant one, so callers can pass
     * typography tokens as they are; null and [Color.Unspecified] keep the styles' own.
     */
    @Stable
    @Composable
    fun textStyles(
        mostSignificantPart: TextStyle = ZcashTheme.extendedTypography.balanceWidgetStyles.first,
        leastSignificantPart: TextStyle = ZcashTheme.extendedTypography.balanceWidgetStyles.second,
        fontWeight: FontWeight? = null,
        leastSignificantColor: Color = Color.Unspecified,
    ) = BalanceTextStyle(
        mostSignificantPart = mostSignificantPart.merge(TextStyle(fontWeight = fontWeight)),
        leastSignificantPart =
            leastSignificantPart.merge(TextStyle(fontWeight = fontWeight, color = leastSignificantColor))
    )
}

@Preview
@Composable
private fun StyledBalancePreview() =
    ZcashTheme {
        BlankSurface {
            Column {
                StyledBalance(
                    balance = Zatoshi(123456789),
                    isHideBalances = false,
                    modifier = Modifier
                )
                StyledBalance(
                    balance = Zatoshi(4000),
                    showDust = false,
                    modifier = Modifier
                )
                StyledBalance(
                    balance = Zatoshi(1),
                    showDust = false,
                    modifier = Modifier
                )
            }
        }
    }

@Preview
@Composable
private fun HiddenStyledBalancePreview() =
    ZcashTheme {
        BlankSurface {
            Column {
                StyledBalance(
                    balance = Zatoshi(123456),
                    isHideBalances = true,
                    modifier = Modifier
                )
            }
        }
    }
