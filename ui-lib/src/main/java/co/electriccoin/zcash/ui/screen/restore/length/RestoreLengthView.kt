package co.electriccoin.zcash.ui.screen.restore.length

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.appbar.ZashiTopAppBarTags
import co.electriccoin.zcash.ui.design.component.BlankBgScaffold
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiIconButton
import co.electriccoin.zcash.ui.design.component.ZashiSmallTopAppBar
import co.electriccoin.zcash.ui.design.component.ZashiTopAppBarBackNavigation
import co.electriccoin.zcash.ui.design.component.ZodlCompactRadioOptionCard
import co.electriccoin.zcash.ui.design.component.rememberZashiFrostState
import co.electriccoin.zcash.ui.design.component.zashiFrostSource
import co.electriccoin.zcash.ui.design.component.zashiFrostedHeader
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.scaffoldPadding
import co.electriccoin.zcash.ui.design.util.stringRes

@Composable
fun RestoreLengthView(state: RestoreLengthState) {
    val hazeState = rememberZashiFrostState()

    BlankBgScaffold(
        topBar = {
            AppBar(
                state = state,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .zashiFrostedHeader(hazeState)
            )
        },
        content = { padding ->
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .zashiFrostSource(hazeState)
            ) {
                Content(
                    state = state,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .scaffoldPadding(padding)
                )
            }
        }
    )
}

@Composable
private fun AppBar(
    state: RestoreLengthState,
    modifier: Modifier = Modifier
) {
    ZashiSmallTopAppBar(
        title = stringResource(R.string.root_existingWallet_restore),
        modifier = modifier,
        navigationAction = {
            ZashiTopAppBarBackNavigation(
                onBack = state.back.onBack,
                modifier = Modifier.testTag(ZashiTopAppBarTags.BACK)
            )
        },
        regularActions = {
            ZashiIconButton(state.dialogButton, modifier = Modifier.size(40.dp))
            Spacer(Modifier.width(20.dp))
        },
        colors =
            ZcashTheme.colors.topAppBarColors.copyColors(
                containerColor = Color.Transparent
            ),
    )
}

@Composable
private fun Content(
    state: RestoreLengthState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
    ) {
        Text(
            text = stringResource(R.string.restore_subtitle),
            style = ZashiTypography.header6,
            color = ZashiColors.Text.textPrimary,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.restoreWallet_length_info),
            style = ZashiTypography.textSm,
            color = ZashiColors.Text.textTertiary
        )
        Spacer(Modifier.height(24.dp))
        Column(modifier = Modifier.selectableGroup()) {
            state.options.forEachIndexed { index, option ->
                if (index > 0) {
                    Spacer(Modifier.height(8.dp))
                }
                ZodlCompactRadioOptionCard(
                    modifier = Modifier.fillMaxWidth(),
                    isChecked = option.isChecked,
                    title = option.title.getValue(),
                    onClick = option.onClick
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        Spacer(Modifier.weight(1f))
        ZashiButton(
            state = state.nextButton,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(RestoreLengthTags.NEXT_BTN),
        )
    }
}

@PreviewScreens
@Composable
private fun Preview() =
    ZcashTheme {
        RestoreLengthView(
            state =
                RestoreLengthState(
                    options =
                        listOf(12, 18, 24).map {
                            RestoreLengthOptionState(
                                title = stringRes(R.string.restoreWallet_length_option, it),
                                isChecked = it == 24,
                                onClick = {}
                            )
                        },
                    nextButton = ButtonState(stringRes(R.string.general_next)) {},
                    dialogButton = IconButtonState(R.drawable.ic_help) {},
                    back = BackNavigation.PredictiveBack {},
                )
        )
    }
