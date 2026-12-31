package co.electriccoin.zcash.ui.design.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography

private val CARD_SHAPE = RoundedCornerShape(16.dp)

private val COMPACT_CARD_SHAPE = RoundedCornerShape(12.dp)

private val RADIO_SIZE = 20.dp

/** Figma's `_Checkbox base` centers the checked dot in the circle at an exact 8/20 diameter ratio. */
private val RADIO_DOT_SIZE = 8.dp

private val UNCHECKED_BORDER_WIDTH = 1.dp

private val CHECKED_BORDER_WIDTH = 2.dp

private val UNCHECKED_RADIO_STROKE_WIDTH = 1.dp

/**
 * A single-choice option card with a radio indicator, a title and a subtitle, styled per the Figma theme spec.
 * Callers group several of them in a `selectableGroup` and keep exactly one [isChecked].
 */
@Composable
fun ZodlRadioOptionCard(
    isChecked: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .clip(CARD_SHAPE)
                .background(ZashiColors.Surfaces.bgPrimary)
                .border(
                    width = if (isChecked) CHECKED_BORDER_WIDTH else UNCHECKED_BORDER_WIDTH,
                    color = if (isChecked) ZashiColors.Text.textPrimary else ZashiColors.Surfaces.strokeSecondary,
                    shape = CARD_SHAPE
                ).radioOption(isChecked = isChecked, onClick = onClick)
                .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioOptionIndicator(isChecked = isChecked)
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                style = ZashiTypography.textSm,
                color = ZashiColors.Text.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = ZashiTypography.textSm,
                color = ZashiColors.Text.textTertiary,
            )
        }
    }
}

/**
 * A single-line [ZodlRadioOptionCard]: a title without a subtitle, filled while unchecked and outlined while checked.
 */
@Composable
fun ZodlCompactRadioOptionCard(
    isChecked: Boolean,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .clip(COMPACT_CARD_SHAPE)
                .background(if (isChecked) ZashiColors.Surfaces.bgPrimary else ZashiColors.Surfaces.bgSecondary)
                .then(
                    if (isChecked) {
                        Modifier.border(CHECKED_BORDER_WIDTH, ZashiColors.Text.textPrimary, COMPACT_CARD_SHAPE)
                    } else {
                        Modifier
                    }
                ).radioOption(isChecked = isChecked, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioOptionIndicator(isChecked = isChecked)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            modifier = Modifier.weight(1f),
            text = title,
            style = ZashiTypography.textMd,
            color = ZashiColors.Text.textPrimary,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun Modifier.radioOption(
    isChecked: Boolean,
    onClick: () -> Unit
): Modifier {
    val haptic = LocalHapticFeedback.current
    val clickAction =
        remember(isChecked, onClick) {
            if (isChecked) {
                onClick
            } else {
                {
                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                    onClick()
                }
            }
        }
    return selectable(
        selected = isChecked,
        onClick = clickAction,
        role = Role.RadioButton,
        indication = null,
        interactionSource = remember { MutableInteractionSource() },
    )
}

@Composable
private fun RadioOptionIndicator(
    isChecked: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        ZashiRadioIndicator(
            isChecked = isChecked,
            checkedContent = {
                Box(
                    modifier =
                        Modifier
                            .size(RADIO_SIZE)
                            .clip(CircleShape)
                            .background(ZashiColors.Text.textPrimary),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(RADIO_DOT_SIZE)
                                .clip(CircleShape)
                                .background(ZashiColors.Surfaces.bgPrimary)
                    )
                }
            },
            uncheckedContent = {
                Box(
                    modifier =
                        Modifier
                            .size(RADIO_SIZE)
                            .clip(CircleShape)
                            .border(UNCHECKED_RADIO_STROKE_WIDTH, ZashiColors.Checkboxes.boxOffStroke, CircleShape)
                )
            }
        )
    }
}

@PreviewScreens
@Composable
private fun Preview() =
    ZcashTheme {
        BlankSurface {
            Column {
                ZodlRadioOptionCard(
                    modifier = Modifier.fillMaxWidth(),
                    isChecked = true,
                    title = "Checked",
                    subtitle = "Subtitle",
                    onClick = {}
                )
                Spacer(modifier = Modifier.height(12.dp))
                ZodlRadioOptionCard(
                    modifier = Modifier.fillMaxWidth(),
                    isChecked = false,
                    title = "Unchecked",
                    subtitle = "Subtitle",
                    onClick = {}
                )
                Spacer(modifier = Modifier.height(12.dp))
                ZodlCompactRadioOptionCard(
                    modifier = Modifier.fillMaxWidth(),
                    isChecked = true,
                    title = "Compact checked",
                    onClick = {}
                )
                Spacer(modifier = Modifier.height(8.dp))
                ZodlCompactRadioOptionCard(
                    modifier = Modifier.fillMaxWidth(),
                    isChecked = false,
                    title = "Compact unchecked",
                    onClick = {}
                )
            }
        }
    }
