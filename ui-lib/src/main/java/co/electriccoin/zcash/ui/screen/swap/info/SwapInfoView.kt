package co.electriccoin.zcash.ui.screen.swap.info

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.screen.common.ZodlInfoBottomSheetView

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwapInfoView(state: SwapInfoState) {
    ZodlInfoBottomSheetView(
        state = state,
        primaryButton = state.primaryButton,
        secondaryButton = state.secondaryButton,
    ) {
        Row(
            modifier =
                androidx.compose.ui.Modifier
                    .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
        ) {
            Text(
                text = state.title.getValue(),
                style = ZashiTypography.textXl,
                fontWeight = FontWeight.SemiBold,
                color = ZashiColors.Text.textPrimary,
            )
            Spacer(10.dp)
            OverlappingProviderIcons(state.providerIcons)
        }
        Spacer(12.dp)
        Text(
            text = state.message.getValue(),
            style = ZashiTypography.textMd,
            color = ZashiColors.Text.textTertiary,
        )
    }
}

/**
 * Every swap provider's logo at 24 dp, each after the first overlapping the one before it inside a 2 dp ring. The size
 * is set rather than intrinsic, as a bitmap logo is drawn larger than the vector ones.
 */
@Composable
private fun OverlappingProviderIcons(icons: List<ImageResource.ByDrawable>) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        icons.forEachIndexed { index, icon ->
            if (index == 0) {
                Image(
                    modifier = Modifier.size(24.dp),
                    painter = painterResource(icon.resource),
                    contentDescription = null
                )
            } else {
                Image(
                    modifier =
                        Modifier
                            .size(28.dp)
                            .offset(x = (-4 * index).dp)
                            .clip(CircleShape)
                            .border(2.dp, ZashiColors.Surfaces.bgPrimary, CircleShape)
                            .padding(2.dp),
                    painter = painterResource(icon.resource),
                    contentDescription = null
                )
            }
        }
    }
}

@PreviewScreens
@Composable
private fun Preview() = ZcashTheme { SwapInfoView(state = SwapInfoState.preview) }
