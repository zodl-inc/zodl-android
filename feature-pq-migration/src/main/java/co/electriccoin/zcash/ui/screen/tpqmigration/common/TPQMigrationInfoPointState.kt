package co.electriccoin.zcash.ui.screen.tpqmigration.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.Compose
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.getValue

/** One icon, title and line of the PQ announcement and help sheets. */
data class TPQMigrationInfoPointState(
    val icon: ImageResource.ByDrawable,
    val title: StringResource,
    val text: StringResource,
)

/** The vectors carry a fixed stroke colour; the icon is tinted with the text colour so it follows the theme. */
@Composable
fun TPQMigrationInfoPoint(
    state: TPQMigrationInfoPointState,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        state.icon.Compose(
            colorFilter = ColorFilter.tint(ZashiColors.Text.textPrimary),
            modifier = Modifier.padding(top = 1.dp).size(20.dp)
        )
        Column {
            Text(
                text = state.title.getValue(),
                color = ZashiColors.Text.textPrimary,
                style = ZashiTypography.textSm,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = state.text.getValue(),
                color = ZashiColors.Text.textTertiary,
                style = ZashiTypography.textSm,
            )
        }
    }
}
