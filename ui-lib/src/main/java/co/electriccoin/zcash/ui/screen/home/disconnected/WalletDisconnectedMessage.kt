package co.electriccoin.zcash.ui.screen.home.disconnected

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.repository.ConnectionProblem
import co.electriccoin.zcash.ui.design.component.BlankSurface
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.home.HomeMessageState
import co.electriccoin.zcash.ui.screen.home.HomeMessageWrapper

@Suppress("ModifierNaming")
@Composable
fun WalletDisconnectedMessage(
    contentPadding: PaddingValues,
    state: WalletDisconnectedMessageState,
    innerModifier: Modifier = Modifier,
) {
    HomeMessageWrapper(
        innerModifier = innerModifier,
        contentPadding = contentPadding,
        onClick = state.onClick,
        start = {
            Image(
                painter = painterResource(R.drawable.ic_message_disconnected),
                contentDescription = null,
                colorFilter = ColorFilter.tint(LocalContentColor.current)
            )
        },
        title = {
            Text(
                state.title.getValue(),
            )
        },
        subtitle = {
            Text(
                text = state.subtitle.getValue(),
            )
        },
        end = null
    )
}

class WalletDisconnectedMessageState(
    val title: StringResource,
    val subtitle: StringResource,
    val onClick: () -> Unit
) : HomeMessageState {
    companion object {
        /** An offline phone reads No Internet Connection; a server that doesn't answer reads Can't Reach the Server. */
        fun create(
            problem: ConnectionProblem,
            onClick: () -> Unit
        ) = when (problem) {
            ConnectionProblem.OFFLINE -> {
                WalletDisconnectedMessageState(
                    title = stringRes(R.string.smartBanner_content_disconnected_title),
                    subtitle = stringRes(R.string.smartBanner_content_disconnected_info),
                    onClick = onClick
                )
            }

            ConnectionProblem.SERVER_UNREACHABLE -> {
                WalletDisconnectedMessageState(
                    title = stringRes(R.string.smartBanner_content_serverUnreachable_title),
                    subtitle = stringRes(R.string.smartBanner_content_serverUnreachable_info),
                    onClick = onClick
                )
            }
        }
    }
}

@PreviewScreens
@Composable
private fun Preview() =
    ZcashTheme {
        BlankSurface {
            WalletDisconnectedMessage(
                contentPadding = PaddingValues(16.dp),
                state =
                    WalletDisconnectedMessageState.create(
                        problem = ConnectionProblem.SERVER_UNREACHABLE,
                        onClick = {}
                    )
            )
        }
    }
