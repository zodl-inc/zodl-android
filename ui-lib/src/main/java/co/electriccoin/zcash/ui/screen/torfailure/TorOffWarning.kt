package co.electriccoin.zcash.ui.screen.torfailure

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.dimensions.ZashiDimensions
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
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

@Composable
internal fun TorOffWarningCard(warning: StyledStringResource) {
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
