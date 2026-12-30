package co.electriccoin.zcash.ui.screen.torfailure

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.dimensions.ZashiDimensions
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StringResourceColor
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.StyledStringStyle
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.styledStringResource
import co.electriccoin.zcash.ui.design.util.withStyle

/** What turning Tor off means for the wallet's IP address, for every sheet that offers it. */
internal fun torOffWarning(isPrivateConnection: Boolean): StyledStringResource =
    styledStringResource(
        if (isPrivateConnection) R.string.torFailureSheet_warningPrivate else R.string.torFailureSheet_warning,
        StringResourceColor.TERTIARY,
        stringRes(R.string.torFailureSheet_warningImportant) withStyle
            StyledStringStyle(
                color = StringResourceColor.UTILITY_WARNING,
                fontWeight = FontWeight.SemiBold
            ),
        stringRes(
            if (isPrivateConnection) {
                R.string.torFailureSheet_warningHidesIp
            } else {
                R.string.torFailureSheet_warningExposesIp
            }
        ) withStyle
            StyledStringStyle(
                color = StringResourceColor.PRIMARY,
                fontWeight = FontWeight.SemiBold
            ),
    )

@Composable
internal fun TorIcon() {
    Image(
        painter = painterResource(R.drawable.ic_tor_settings),
        contentDescription = null,
        modifier = Modifier.size(44.dp),
    )
}

/** The content of every sheet that offers to turn Tor off: one can replace the other, so the buttons must not move. */
@Composable
internal fun TorOffSheetContent(
    title: StringResource,
    body: StringResource,
    warning: StyledStringResource,
    topButton: ButtonState,
    turnOffButton: ButtonState,
    contentPadding: PaddingValues,
    icon: @Composable () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = contentPadding.calculateBottomPadding()),
    ) {
        icon()
        Spacer(12.dp)
        Text(
            text = title.getValue(),
            style = ZashiTypography.textXl,
            fontWeight = FontWeight.SemiBold,
            color = ZashiColors.Text.textPrimary,
        )
        Spacer(4.dp)
        Text(
            text = body.getValue(),
            style = ZashiTypography.textSm,
            color = ZashiColors.Text.textTertiary,
        )
        Spacer(20.dp)
        TorOffWarningCard(warning)
        Spacer(24.dp)
        ZashiButton(
            state = topButton,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(12.dp)
        ZashiButton(
            state = turnOffButton,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TorOffWarningCard(warning: StyledStringResource) {
    val shape = RoundedCornerShape(ZashiDimensions.Radius.radius2xl)
    Text(
        text = warning.getValue(),
        style = ZashiTypography.textSm,
        modifier =
            Modifier
                .fillMaxWidth()
                .background(ZashiColors.Surfaces.bgPrimary, shape)
                .border(BorderStroke(1.dp, ZashiColors.Surfaces.strokeSecondary), shape)
                .padding(16.dp),
    )
}
