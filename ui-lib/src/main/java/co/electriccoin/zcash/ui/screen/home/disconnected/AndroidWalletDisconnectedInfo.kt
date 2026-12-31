package co.electriccoin.zcash.ui.screen.home.disconnected

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiButtonDefaults
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.screen.common.ZodlInfoBottomSheetView
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun AndroidWalletDisconnectedInfo(args: WalletDisconnectedInfo) {
    val vm = koinViewModel<WalletDisconnectedInfoVM> { parametersOf(args) }
    val state by vm.state.collectAsStateWithLifecycle()
    WalletDisconnectedInfoView(state)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletDisconnectedInfoView(state: WalletDisconnectedInfoState?) {
    ZodlInfoBottomSheetView(state = state) { innerState ->
        Image(painterResource(R.drawable.ic_info_wallet_disconnected), contentDescription = null)
        Spacer(12.dp)
        Text(
            text = innerState.title.getValue(),
            color = ZashiColors.Text.textPrimary,
            style = ZashiTypography.textXl,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(12.dp)
        Text(
            text = innerState.message.getValue(),
            color = ZashiColors.Text.textTertiary,
            style = ZashiTypography.textMd,
        )
        innerState.torMessage?.let {
            Spacer(12.dp)
            Text(
                text = it.getValue(),
                color = ZashiColors.Text.textTertiary,
                style = ZashiTypography.textMd,
            )
        }
        Spacer(32.dp)
        innerState.secondaryButton?.let {
            ZashiButton(
                state = it,
                modifier = Modifier.fillMaxWidth(),
                defaultPrimaryColors = ZashiButtonDefaults.secondaryColors(),
            )
            Spacer(8.dp)
        }
        ZashiButton(state = innerState.primaryButton, modifier = Modifier.fillMaxWidth())
    }
}

/** The help sheet for the problem that the tapped banner showed: no internet if [isOffline], else a silent server. */
@Serializable
data class WalletDisconnectedInfo(
    val isOffline: Boolean
)

@PreviewScreens
@Composable
private fun ServerUnreachableWithTorPreview() =
    ZcashTheme {
        WalletDisconnectedInfoView(WalletDisconnectedInfoState.preview)
    }

@PreviewScreens
@Composable
private fun OfflinePreview() =
    ZcashTheme {
        WalletDisconnectedInfoView(WalletDisconnectedInfoState.previewOffline)
    }
