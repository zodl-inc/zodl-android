@file:Suppress("TooManyFunctions")

package co.electriccoin.zcash.ui.screen.swap.quote

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.design.component.SegmentedControlItem
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.component.SwapQuoteHeaderState
import co.electriccoin.zcash.ui.design.component.ZashiAutoSizeText
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiButtonDefaults
import co.electriccoin.zcash.ui.design.component.ZashiFrostedSheetHeader
import co.electriccoin.zcash.ui.design.component.ZashiHorizontalDivider
import co.electriccoin.zcash.ui.design.component.ZashiInfoText
import co.electriccoin.zcash.ui.design.component.ZashiModalBottomSheetDragHandle
import co.electriccoin.zcash.ui.design.component.ZashiScreenModalBottomSheet
import co.electriccoin.zcash.ui.design.component.ZashiSwapQuoteHeader
import co.electriccoin.zcash.ui.design.component.ZodlTabLayout
import co.electriccoin.zcash.ui.design.component.rememberZashiFrostState
import co.electriccoin.zcash.ui.design.component.zashiFrostSource
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.balances.LocalBalancesAvailable
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.PressMorphDefaults
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.pressMorph

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SwapQuoteView(state: SwapQuoteState?) {
    ZashiScreenModalBottomSheet(
        state = state,
        dragHandle =
            if (state is SwapQuoteState.Success) {
                null
            } else {
                { ZashiModalBottomSheetDragHandle() }
            },
        content = { innerState, contentPadding ->
            when (innerState) {
                is SwapQuoteState.Success -> {
                    Success(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .weight(1f, false),
                        state = innerState,
                        contentPadding = contentPadding
                    )
                }

                is SwapQuoteState.Error -> {
                    Error(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .weight(1f, false),
                        state = innerState,
                        contentPadding = contentPadding
                    )
                }
            }
        }
    )
}

@Composable
private fun Error(
    state: SwapQuoteState.Error,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    Column(
        modifier =
            modifier
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 24.dp,
                    end = 24.dp,
                    bottom = contentPadding.calculateBottomPadding()
                )
    ) {
        if (state.icon is ImageResource.ByDrawable) {
            Image(
                modifier = Modifier.align(Alignment.CenterHorizontally),
                painter = painterResource(state.icon.resource),
                contentDescription = null
            )
        }
        Spacer(8.dp)
        Text(
            modifier = Modifier.fillMaxWidth(),
            text = state.title.getValue(),
            textAlign = TextAlign.Center,
            style = ZashiTypography.header6,
            fontWeight = FontWeight.SemiBold,
            color = ZashiColors.Text.textPrimary
        )
        Spacer(8.dp)
        Text(
            modifier = Modifier.fillMaxWidth(),
            text = state.subtitle.getValue(),
            textAlign = TextAlign.Center,
            style = ZashiTypography.textSm,
            color = ZashiColors.Text.textTertiary
        )
        Spacer(36.dp)
        ZashiButton(
            state = state.negativeButton,
            modifier = Modifier.fillMaxWidth(),
            defaultPrimaryColors = ZashiButtonDefaults.destructive1Colors()
        )
        Spacer(8.dp)
        ZashiButton(
            state = state.positiveButton,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private enum class SwapQuoteTab { BREAKDOWN, COMPARISON }

/**
 * The tab switch keeps AnimatedContent's default fade and scale, but does not clip its content, so the selected
 * provider row's ring, drawn just outside the row, is never cut off.
 */
private const val TAB_FADE_IN_MILLIS = 220

private const val TAB_FADE_OUT_MILLIS = 90

private const val TAB_INITIAL_SCALE = 0.92f

@Suppress("MagicNumber", "LongMethod")
@Composable
private fun Success(
    state: SwapQuoteState.Success,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    val hazeState = rememberZashiFrostState()
    var headerHeight by remember { mutableStateOf(0.dp) }
    Box(modifier = modifier) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .zashiFrostSource(hazeState)
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = 24.dp,
                        end = 24.dp,
                        top = headerHeight,
                        bottom = contentPadding.calculateBottomPadding()
                    )
        ) {
            CompositionLocalProvider(LocalBalancesAvailable provides true) {
                ZashiSwapQuoteHeader(
                    state =
                        SwapQuoteHeaderState(
                            from = state.from,
                            to = state.to
                        ),
                    color = ZashiColors.Utility.Gray.utilityGray50
                )
            }

            val comparison = state.comparison
            if (comparison != null) {
                Spacer(16.dp)
                var tab by rememberSaveable { mutableStateOf(SwapQuoteTab.BREAKDOWN) }
                ZodlTabLayout(
                    items =
                        listOf(
                            SegmentedControlItem(
                                text = comparison.breakdownTab,
                                isSelected = tab == SwapQuoteTab.BREAKDOWN,
                                onClick = { tab = SwapQuoteTab.BREAKDOWN }
                            ),
                            SegmentedControlItem(
                                text = comparison.comparisonTab,
                                isSelected = tab == SwapQuoteTab.COMPARISON,
                                onClick = { tab = SwapQuoteTab.COMPARISON }
                            ),
                        ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(24.dp)
                AnimatedContent(
                    targetState = tab,
                    modifier = Modifier.fillMaxWidth(),
                    transitionSpec = {
                        (
                            fadeIn(tween(TAB_FADE_IN_MILLIS, delayMillis = TAB_FADE_OUT_MILLIS)) +
                                scaleIn(
                                    animationSpec = tween(TAB_FADE_IN_MILLIS, delayMillis = TAB_FADE_OUT_MILLIS),
                                    initialScale = TAB_INITIAL_SCALE
                                )
                        ).togetherWith(fadeOut(tween(TAB_FADE_OUT_MILLIS))) using SizeTransform(clip = false)
                    }
                ) { targetTab ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        when (targetTab) {
                            SwapQuoteTab.COMPARISON -> ComparisonContent(comparison)
                            SwapQuoteTab.BREAKDOWN -> BreakdownContent(state)
                        }
                        Spacer(24.dp)
                    }
                }
            } else {
                Spacer(32.dp)
                BreakdownContent(state)
            }

            if (state.infoText != null) {
                if (comparison != null) {
                    Spacer(24.dp)
                } else {
                    Spacer(48.dp)
                }
                ZashiInfoText(
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    textModifier = Modifier.padding(top = 4.dp),
                    text = state.infoText.getValue()
                )
            }
            Spacer(28.dp)
            ZashiButton(
                modifier = Modifier.fillMaxWidth(),
                state = state.primaryButton
            )
        }

        ZashiFrostedSheetHeader(
            hazeState = hazeState,
            modifier = Modifier.align(Alignment.TopCenter),
            onHeightChanged = { headerHeight = it },
            title = { SuccessTitle(state) }
        )
    }
}

@Suppress("MagicNumber")
@Composable
private fun SuccessTitle(state: SwapQuoteState.Success) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = state.title.getValue(),
            style = ZashiTypography.header6,
            fontWeight = FontWeight.SemiBold,
            color = ZashiColors.Text.textPrimary,
            textAlign = TextAlign.Center
        )
        (state.providerIcon as? ImageResource.ByDrawable)?.let {
            Spacer(8.dp)
            Image(
                modifier = Modifier.size(28.dp),
                painter = painterResource(it.resource),
                contentDescription = null
            )
        }
    }
}

@Suppress("MagicNumber")
@Composable
private fun ColumnScope.BreakdownContent(state: SwapQuoteState.Success) {
    state.items.forEachIndexed { index, item ->
        if (index != 0) {
            Spacer(12.dp)
        }
        SwapQuoteInfo(item)
    }
    Spacer(12.dp)
    ZashiHorizontalDivider()
    Spacer(12.dp)
    SwapQuoteInfo(
        item = state.amount,
        descriptionStyle = ZashiTypography.textSm,
        descriptionFontWeight = FontWeight.Medium,
        descriptionColor = ZashiColors.Text.textPrimary
    )
}

@Suppress("MagicNumber")
@Composable
private fun ComparisonContent(state: SwapQuoteComparisonState) {
    Column(modifier = Modifier.fillMaxWidth().selectableGroup()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = state.providerHeader.getValue(),
                style = ZashiTypography.textSm,
                color = ZashiColors.Text.textTertiary
            )
            Spacer(1f)
            Text(
                text = state.amountHeader.getValue(),
                style = ZashiTypography.textSm,
                color = ZashiColors.Text.textTertiary
            )
        }
        Spacer(16.dp)
        state.rows.forEachIndexed { index, row ->
            if (index != 0) {
                Spacer(8.dp)
            }
            ProviderQuoteRow(row)
        }
    }
}

/**
 * A provider's quote as a selectable card, per Figma: the selected card is filled with the primary surface, outlined
 * and ringed; every other card is filled with the secondary gray and has no outline.
 */
@Suppress("MagicNumber")
@Composable
private fun ProviderQuoteRow(state: SwapProviderQuoteState) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(16.dp)
    val ringColor = ZashiColors.Utility.Gray.utilityGray200
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .pressMorph(interactionSource, PressMorphDefaults.PRESSED_SCALE_SUBTLE)
                .then(
                    if (state.isSelected) {
                        Modifier
                            .selectionRing(color = ringColor, width = 2.dp, cornerRadius = 16.dp)
                            .clip(shape)
                            .background(ZashiColors.Surfaces.bgPrimary)
                            .border(width = 1.dp, color = ZashiColors.Utility.Gray.utilityGray900, shape = shape)
                    } else {
                        Modifier
                            .clip(shape)
                            .background(ZashiColors.Utility.Gray.utilityGray50)
                    }
                ).selectable(
                    selected = state.isSelected,
                    interactionSource = interactionSource,
                    indication = ripple(),
                    role = Role.RadioButton,
                    onClick = {
                        if (!state.isSelected) {
                            runCatching { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                        }
                        state.onClick()
                    }
                ).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        (state.icon as? ImageResource.ByDrawable)?.let {
            Image(
                modifier = Modifier.size(20.dp),
                painter = painterResource(it.resource),
                contentDescription = null
            )
            Spacer(8.dp)
        }
        Text(
            text = state.name.getValue(),
            style = ZashiTypography.textMd,
            fontWeight = FontWeight.Medium,
            color = ZashiColors.Text.textPrimary
        )
        Spacer(1f)
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = state.amount.getValue(),
                style = ZashiTypography.textMd,
                fontWeight = FontWeight.Medium,
                color = ZashiColors.Text.textPrimary
            )
            Text(
                text = state.fiatAmount.getValue(),
                style = ZashiTypography.textXs,
                color = ZashiColors.Text.textTertiary
            )
        }
    }
}

/** Figma's inner focus ring: a [width] wide band drawn just outside the bounds, which leaves the layout unchanged. */
private fun Modifier.selectionRing(
    color: Color,
    width: Dp,
    cornerRadius: Dp
): Modifier =
    drawBehind {
        val stroke = width.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(-stroke / 2, -stroke / 2),
            size = Size(size.width + stroke, size.height + stroke),
            cornerRadius = CornerRadius(cornerRadius.toPx() + stroke / 2),
            style = Stroke(width = stroke)
        )
    }

@Composable
fun SwapQuoteInfo(
    item: SwapQuoteInfoItem,
    descriptionStyle: TextStyle = ZashiTypography.textSm,
    descriptionFontWeight: FontWeight = FontWeight.Normal,
    descriptionColor: Color = ZashiColors.Text.textTertiary
) {
    Row {
        Text(
            modifier = Modifier.weight(1f),
            text = item.description.getValue(),
            style = descriptionStyle,
            fontWeight = descriptionFontWeight,
            color = descriptionColor
        )
        Column(
            horizontalAlignment = Alignment.End
        ) {
            SelectionContainer {
                ZashiAutoSizeText(
                    text = item.title.getValue(),
                    style = ZashiTypography.textSm,
                    fontWeight = FontWeight.Medium,
                    color = ZashiColors.Text.textPrimary,
                    maxLines = 1
                )
            }
            if (item.subtitle != null) {
                SelectionContainer {
                    ZashiAutoSizeText(
                        text = item.subtitle.getValue(),
                        style = ZashiTypography.textXs,
                        color = ZashiColors.Text.textTertiary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@PreviewScreens
@Composable
private fun SuccessPreview() = ZcashTheme { SwapQuoteView(state = SwapQuoteState.preview) }

@PreviewScreens
@Composable
private fun PayPreview() = ZcashTheme { SwapQuoteView(state = SwapQuoteState.previewPay) }

@PreviewScreens
@Composable
private fun ComparisonPreview() = ZcashTheme { SwapQuoteView(state = SwapQuoteState.previewComparison) }

@PreviewScreens
@Composable
private fun ErrorPreview() = ZcashTheme { SwapQuoteView(state = SwapQuoteState.previewError) }
