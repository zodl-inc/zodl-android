package co.electriccoin.zcash.ui.screen.home.syncing

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.BlankSurface
import co.electriccoin.zcash.ui.design.component.ZashiCircularProgressIndicatorByPercent
import co.electriccoin.zcash.ui.design.component.ZashiIndeterminateCircularProgressIndicator
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.screen.home.HomeMessageState
import co.electriccoin.zcash.ui.screen.home.HomeMessageWrapper
import kotlin.math.roundToInt

@Suppress("ModifierNaming")
@Composable
fun WalletSyncingMessage(
    contentPadding: PaddingValues,
    state: WalletSyncingMessageState,
    innerModifier: Modifier = Modifier,
) {
    HomeMessageWrapper(
        innerModifier = innerModifier,
        contentPadding = contentPadding,
        onClick = state.onClick,
        start = {
            if (state.isProgressKnown) {
                ZashiCircularProgressIndicatorByPercent(
                    modifier = Modifier.size(20.dp),
                    progressPercent = state.progress,
                )
            } else {
                ZashiIndeterminateCircularProgressIndicator(modifier = Modifier.size(20.dp))
            }
        },
        title = {
            Text(
                text =
                    if (state.isProgressKnown) {
                        stringResource(R.string.home_message_syncing_title, state.progress)
                    } else {
                        stringResource(R.string.home_message_syncing_title_plain)
                    },
            )
        },
        subtitle = {
            Text(
                text = stringResource(R.string.smartBanner_content_sync_info),
            )
        },
        end = null
    )
}

/**
 * [progress] is the engine's number as a percentage. The engine reads 100% for a wallet that was synced when it was
 * last closed until its first scheduling round has learnt how far behind the wallet is, and only then drops to the
 * catch-up's own low figure (MOB-2651). "100% Complete" on a banner that says the wallet is syncing would be wrong,
 * so a figure of 100% and above, like a negative one, shows a spinner and the plain title instead. The app never
 * derives a figure of its own.
 */
class WalletSyncingMessageState(
    val progress: Float,
    val onClick: () -> Unit
) : HomeMessageState {
    /** Judged on the figure the title prints (one decimal), so "100.0% Complete" is never shown. */
    val isProgressKnown: Boolean
        get() = progress >= 0f && (progress * TENTHS_PER_PERCENT).roundToInt() < FULL_IN_TENTHS

    private companion object {
        const val TENTHS_PER_PERCENT = 10
        const val FULL_IN_TENTHS = 1000
    }
}

@PreviewScreens
@Composable
private fun Preview() =
    ZcashTheme {
        val progress by animateFloatAsState(50f, label = "progress", animationSpec = tween(10000))

        BlankSurface {
            WalletSyncingMessage(
                contentPadding = PaddingValues(16.dp),
                state =
                    WalletSyncingMessageState(
                        progress = progress,
                        onClick = {}
                    )
            )
        }
    }
