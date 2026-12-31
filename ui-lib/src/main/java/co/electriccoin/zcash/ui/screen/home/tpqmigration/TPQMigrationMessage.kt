package co.electriccoin.zcash.ui.screen.home.tpqmigration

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
import co.electriccoin.zcash.ui.design.component.BlankSurface
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.home.HomeMessageState
import co.electriccoin.zcash.ui.screen.home.HomeMessageWrapper
import co.electriccoin.zcash.ui.design.R as DesignR

/**
 * "New: Post Quantum Address" prompt in the wallet-status widget. Optional and not dismissible; the View button
 * opens the announcement sheet. Same shape as the Coinholder Polling prompt.
 */
@Suppress("ModifierNaming")
@Composable
fun TPQMigrationMessage(
    contentPadding: PaddingValues,
    state: TPQMigrationMessageState,
    innerModifier: Modifier = Modifier,
) {
    HomeMessageWrapper(
        innerModifier = innerModifier,
        contentPadding = contentPadding,
        onClick = state.onClick,
        contentHorizontalPadding = 24.dp,
        contentVerticalPadding = 14.dp,
        start = {
            Image(
                painter = painterResource(R.drawable.ic_message_quantum_safe),
                contentDescription = null,
                colorFilter = ColorFilter.tint(LocalContentColor.current)
            )
        },
        title = { Text(state.title.getValue()) },
        subtitle = { Text(state.subtitle.getValue()) },
        end = { ZashiButton(minHeight = 36.dp, state = state.button) }
    )
}

/** [onClick] is the tap on the prompt itself; [button] is its View button. */
data class TPQMigrationMessageState(
    val title: StringResource,
    val subtitle: StringResource,
    val button: ButtonState,
    val onClick: () -> Unit,
) : HomeMessageState {
    companion object {
        val preview = create(onView = {})

        /** The prompt and its View button both run [onView]. */
        fun create(onView: () -> Unit) =
            TPQMigrationMessageState(
                title = stringRes(DesignR.string.home_message_pqMigration_title),
                subtitle = stringRes(DesignR.string.home_message_pqMigration_subtitle),
                button =
                    ButtonState(
                        text = stringRes(DesignR.string.home_message_pqMigration_button),
                        onClick = onView
                    ),
                onClick = onView,
            )
    }
}

@PreviewScreens
@Composable
private fun Preview() =
    ZcashTheme {
        BlankSurface {
            TPQMigrationMessage(
                state = TPQMigrationMessageState.preview,
                contentPadding = PaddingValues()
            )
        }
    }
