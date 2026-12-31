package co.electriccoin.zcash.ui.screen.tpqmigration.announcement

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.component.QuantumSafeMedallion
import co.electriccoin.zcash.ui.design.component.QuantumSafeMedallionStyle
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.screen.common.ZodlInfoBottomSheetView
import co.electriccoin.zcash.ui.screen.tpqmigration.common.TPQMigrationInfoPoint
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Serializable
data object TPQMigrationAnnouncementArgs

@Composable
fun TPQMigrationAnnouncementScreen() {
    val vm = koinViewModel<TPQMigrationAnnouncementVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    TPQMigrationAnnouncementView(state)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TPQMigrationAnnouncementView(state: TPQMigrationAnnouncementState) {
    ZodlInfoBottomSheetView(
        state = state,
        primaryButton = state.moveFundsButton,
        secondaryButton = state.notNowButton,
        hero = { QuantumSafeMedallion(QuantumSafeMedallionStyle.HERO) },
    ) { innerState ->
        Text(
            modifier = Modifier.fillMaxWidth(),
            text = innerState.title.getValue(),
            color = ZashiColors.Text.textPrimary,
            style = ZashiTypography.textXl,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(8.dp)
        Text(
            modifier = Modifier.fillMaxWidth(),
            text = innerState.body.getValue(),
            color = ZashiColors.Text.textTertiary,
            style = ZashiTypography.textSm,
            textAlign = TextAlign.Center,
        )
        Spacer(24.dp)
        innerState.points.forEachIndexed { index, point ->
            if (index != 0) Spacer(16.dp)
            TPQMigrationInfoPoint(point)
        }
    }
}

@PreviewScreens
@Composable
private fun TPQMigrationAnnouncementPreview() =
    ZcashTheme {
        TPQMigrationAnnouncementView(TPQMigrationAnnouncementState.preview)
    }
