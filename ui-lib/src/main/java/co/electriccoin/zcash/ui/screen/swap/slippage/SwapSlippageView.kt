package co.electriccoin.zcash.ui.screen.swap.slippage

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.appbar.ZashiTopAppBarTags
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.component.TransparentBgScaffold
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiCard
import co.electriccoin.zcash.ui.design.component.ZashiDisclaimer
import co.electriccoin.zcash.ui.design.component.ZashiDisclaimerState
import co.electriccoin.zcash.ui.design.component.ZashiModalBottomSheetDefaults
import co.electriccoin.zcash.ui.design.component.ZashiScreenModalBottomSheet
import co.electriccoin.zcash.ui.design.component.ZashiSmallTopAppBar
import co.electriccoin.zcash.ui.design.component.ZashiTopAppBarCloseNavigation
import co.electriccoin.zcash.ui.design.component.rememberZashiFrostState
import co.electriccoin.zcash.ui.design.component.zashiFrostSource
import co.electriccoin.zcash.ui.design.component.zashiFrostedHeader
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.asScaffoldPaddingValues
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.styledStringResource
import co.electriccoin.zcash.ui.screen.swap.slippage.SwapSlippageInfoState.Mode.HIGH
import co.electriccoin.zcash.ui.screen.swap.slippage.SwapSlippageInfoState.Mode.LOW
import co.electriccoin.zcash.ui.screen.swap.slippage.SwapSlippageInfoState.Mode.MEDIUM

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwapSlippageView(state: SwapSlippageState?) {
    ZashiScreenModalBottomSheet(
        state = state,
        dragHandle = null,
        sheetGesturesEnabled = false,
        content = { innerState, _ ->
            val hazeState = rememberZashiFrostState()
            TransparentBgScaffold(
                modifier = Modifier.fillMaxSize(),
                topBar = {
                    TopAppBar(
                        innerState = innerState,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .zashiFrostedHeader(
                                    hazeState = hazeState,
                                    frostColor = ZashiModalBottomSheetDefaults.ContainerColor,
                                    fallbackColor = ZashiModalBottomSheetDefaults.ContainerColor
                                )
                    )
                }
            ) { padding ->
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .zashiFrostSource(hazeState)
                ) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(padding.asScaffoldPaddingValues())
                    ) {
                        Text(
                            text = stringResource(R.string.swapAndPay_slippage),
                            style = ZashiTypography.header6,
                            fontWeight = FontWeight.SemiBold,
                            color = ZashiColors.Text.textPrimary
                        )
                        Spacer(8.dp)
                        Text(
                            text = stringResource(R.string.swapAndPay_slippageDesc),
                            style = ZashiTypography.textSm,
                            color = ZashiColors.Text.textTertiary
                        )
                        Spacer(24.dp)
                        SlippagePicker(state = innerState.picker)
                        if (innerState.info != null) {
                            Spacer(20.dp)
                            SlippageInfoCard(innerState.info)
                        }
                        Spacer(1f)
                        innerState.warning?.let {
                            ZashiDisclaimer(state = it)
                        }
                        Spacer(28.dp)
                        ZashiButton(
                            modifier = Modifier.fillMaxWidth(),
                            state = innerState.primary
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun SlippageInfoCard(state: SwapSlippageInfoState) {
    val containerColor by animateColorAsState(state.mode.containerColor)
    val titleColor by animateColorAsState(state.mode.titleColor)

    ZashiCard(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = containerColor
            ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Text(
            text = state.title.getValue() + state.additional?.let { " " + it.getValue() }.orEmpty(),
            style = ZashiTypography.textSm,
            fontWeight = FontWeight.SemiBold,
            color = titleColor
        )
    }
}

@Composable
private fun TopAppBar(
    innerState: SwapSlippageState,
    modifier: Modifier = Modifier
) {
    ZashiSmallTopAppBar(
        modifier = modifier,
        navigationAction = {
            ZashiTopAppBarCloseNavigation(
                onBack = innerState.back.onBack,
                modifier = Modifier.testTag(ZashiTopAppBarTags.BACK)
            )
        },
        colors =
            ZcashTheme.colors.topAppBarColors.copyColors(
                containerColor = Color.Transparent
            ),
    )
}

private val SwapSlippageInfoState.Mode.containerColor: Color
    @Composable get() =
        when (this) {
            LOW -> ZashiColors.Surfaces.bgPrimary
            MEDIUM -> ZashiColors.Utility.WarningYellow.utilityOrange50
            HIGH -> ZashiColors.Utility.ErrorRed.utilityError50
        }

private val SwapSlippageInfoState.Mode.titleColor: Color
    @Composable get() =
        when (this) {
            LOW -> ZashiColors.Utility.Gray.utilityGray600
            MEDIUM -> ZashiColors.Utility.WarningYellow.utilityOrange600
            HIGH -> ZashiColors.Utility.ErrorRed.utilityError600
        }

@PreviewScreens
@Composable
private fun Preview() =
    ZcashTheme {
        SwapSlippageView(
            state =
                SwapSlippageState(
                    back = BackNavigation.PredictiveBack {},
                    picker = SlippagePickerState { },
                    info =
                        SwapSlippageInfoState(
                            title = stringRes("Title"),
                            additional = stringRes("Title"),
                            mode = SwapSlippageInfoState.Mode.HIGH,
                        ),
                    warning =
                        ZashiDisclaimerState.warning(
                            styledStringResource(
                                R.string.swap_slippage_low_warning,
                                null as androidx.compose.ui.text.font.FontWeight?,
                                "under 2%",
                                "2% or higher"
                            )
                        ),
                    primary =
                        ButtonState(
                            text = stringRes("Confirm")
                        ),
                )
        )
    }
