package co.electriccoin.zcash.ui.screen.home.connection

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.BlankSurface
import co.electriccoin.zcash.ui.design.component.ZashiIndeterminateCircularProgressIndicator
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.home.HomeMessageState
import co.electriccoin.zcash.ui.screen.home.HomeMessageWrapper

/** Connecting, Reconnecting and No Internet: a spinner while [WalletConnectionMessageState.isInProgress]. */
@Suppress("ModifierNaming")
@Composable
fun WalletConnectionMessage(
    contentPadding: PaddingValues,
    state: WalletConnectionMessageState,
    innerModifier: Modifier = Modifier,
) {
    HomeMessageWrapper(
        innerModifier = innerModifier,
        contentPadding = contentPadding,
        onClick = state.onClick,
        start = {
            if (state.isInProgress) {
                ZashiIndeterminateCircularProgressIndicator(modifier = Modifier.size(20.dp))
            } else {
                Image(
                    painter = painterResource(R.drawable.ic_message_disconnected),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(LocalContentColor.current)
                )
            }
        },
        title = { Text(state.title.getValue()) },
        subtitle = { Text(state.subtitle.getValue()) },
        end = null
    )
}

data class WalletConnectionMessageState(
    val title: StringResource,
    val subtitle: StringResource,
    val isInProgress: Boolean,
    val onClick: (() -> Unit)?,
) : HomeMessageState {
    companion object {
        val previewConnecting =
            WalletConnectionMessageState(
                title = stringRes(R.string.home_message_connecting_title),
                subtitle = stringRes(R.string.home_message_connecting_subtitle),
                isInProgress = true,
                onClick = null,
            )

        val previewStillConnectingTor =
            WalletConnectionMessageState(
                title = stringRes(R.string.home_message_still_connecting_tor_title),
                subtitle = stringRes(R.string.home_message_connecting_subtitle),
                isInProgress = true,
                onClick = null,
            )

        val previewReconnecting =
            WalletConnectionMessageState(
                title = stringRes(R.string.home_message_reconnecting_title),
                subtitle = stringRes(R.string.home_message_reconnecting_subtitle),
                isInProgress = true,
                onClick = null,
            )

        val previewNoInternet =
            WalletConnectionMessageState(
                title = stringRes(R.string.home_message_no_internet_title),
                subtitle = stringRes(R.string.home_message_no_internet_subtitle),
                isInProgress = false,
                onClick = {},
            )
    }
}

@PreviewScreens
@Composable
private fun ConnectingPreview() =
    ZcashTheme {
        BlankSurface {
            WalletConnectionMessage(
                state = WalletConnectionMessageState.previewConnecting,
                contentPadding = PaddingValues(16.dp)
            )
        }
    }

@PreviewScreens
@Composable
private fun StillConnectingTorPreview() =
    ZcashTheme {
        BlankSurface {
            WalletConnectionMessage(
                state = WalletConnectionMessageState.previewStillConnectingTor,
                contentPadding = PaddingValues(16.dp)
            )
        }
    }

@PreviewScreens
@Composable
private fun ReconnectingPreview() =
    ZcashTheme {
        BlankSurface {
            WalletConnectionMessage(
                state = WalletConnectionMessageState.previewReconnecting,
                contentPadding = PaddingValues(16.dp)
            )
        }
    }

@PreviewScreens
@Composable
private fun NoInternetPreview() =
    ZcashTheme {
        BlankSurface {
            WalletConnectionMessage(
                state = WalletConnectionMessageState.previewNoInternet,
                contentPadding = PaddingValues(16.dp)
            )
        }
    }
