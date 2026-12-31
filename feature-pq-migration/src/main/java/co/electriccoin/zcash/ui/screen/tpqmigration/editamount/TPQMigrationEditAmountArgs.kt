@file:Suppress("TooManyFunctions")

package co.electriccoin.zcash.ui.screen.tpqmigration.editamount

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiCheckboxIndicator
import co.electriccoin.zcash.ui.design.component.ZashiChipButton
import co.electriccoin.zcash.ui.design.component.ZashiIconButton
import co.electriccoin.zcash.ui.design.component.ZashiMaxChip
import co.electriccoin.zcash.ui.design.component.ZashiNumberTextField
import co.electriccoin.zcash.ui.design.component.ZashiScreenModalBottomSheet
import co.electriccoin.zcash.ui.design.component.ZashiTextButton
import co.electriccoin.zcash.ui.design.component.listitem.BaseListItem
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.Compose
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.getValue
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Serializable
data object TPQMigrationEditAmountArgs

@Composable
fun TPQMigrationEditAmountScreen() {
    val vm = koinViewModel<TPQMigrationEditAmountVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    TPQMigrationEditAmountView(state)
}

private val CONTENT_PADDING = PaddingValues(horizontal = 24.dp)

/** The chips are 32 dp high in a 48 dp touch target: the spacing around their row leaves out the 8 dp each side. */
private val CHIP_TOUCH_INSET = 8.dp

/**
 * The pool card and the "Moving X of Y" line scroll, while the warning and the buttons stay pinned at the bottom, above
 * the keyboard. The sheet always has its full height, so opening the keyboard does not move it. The keyboard's action
 * key closes the keyboard.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TPQMigrationEditAmountView(state: TPQMigrationEditAmountState?) {
    ZashiScreenModalBottomSheet(
        state = state,
        content = { innerState, contentPadding ->
            val scrollState = rememberScrollState()
            val keyboardController = LocalSoftwareKeyboardController.current
            val keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done)
            val keyboardActions = KeyboardActions(onDone = { keyboardController?.hide() })
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(CONTENT_PADDING)
            ) {
                Header(innerState)
                Spacer(16.dp)
                Text(
                    modifier = Modifier.fillMaxWidth(),
                    text = innerState.subtitle.getValue(),
                    style = ZashiTypography.textSm,
                    color = ZashiColors.Text.textTertiary,
                    textAlign = TextAlign.Center,
                )
                if (innerState.pools.isNotEmpty()) {
                    Spacer(24.dp - CHIP_TOUCH_INSET)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        innerState.pools.forEach { PoolChip(it) }
                    }
                }
                innerState.pool?.let {
                    Spacer(if (innerState.pools.isNotEmpty()) 24.dp - CHIP_TOUCH_INSET else 24.dp)
                    PoolCard(
                        state = it,
                        message = innerState.tooLargeError ?: innerState.minimumError,
                        keyboardOptions = keyboardOptions,
                        keyboardActions = keyboardActions
                    )
                }
                Spacer(24.dp)
                Moving(innerState)
                Spacer(16.dp)
            }
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(CONTENT_PADDING)
                        .padding(bottom = contentPadding.calculateBottomPadding())
            ) {
                Spacer(8.dp)
                innerState.warning?.let {
                    Warning(it)
                    Spacer(24.dp)
                    it.button?.let { button ->
                        ZashiButton(state = button, modifier = Modifier.fillMaxWidth())
                        Spacer(12.dp)
                    }
                }
                ZashiButton(state = innerState.doneButton, modifier = Modifier.fillMaxWidth())
            }
        }
    )
}

/** The X on the left and the title centered, like the toolbar of the iOS sheet. */
@Composable
private fun Header(state: TPQMigrationEditAmountState) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        ZashiIconButton(
            state = state.closeButton,
            modifier =
                Modifier
                    .align(Alignment.CenterStart)
                    .background(ZashiColors.Surfaces.bgSecondary, CircleShape),
            iconTint = ZashiColors.Text.textPrimary,
        )
        Text(
            text = state.title.getValue(),
            style = ZashiTypography.textMd,
            fontWeight = FontWeight.SemiBold,
            color = ZashiColors.Text.textPrimary,
        )
    }
}

/**
 * A selected chip is filled with the primary text colour. The chip is drawn compact but reserves a 48 dp touch target.
 */
@Composable
private fun PoolChip(state: TPQMigrationEditAmountState.ChipPoolState) {
    ZashiChipButton(
        state = state.chip,
        shape = CircleShape,
        color = if (state.isSelected) ZashiColors.Text.textPrimary else ZashiColors.Surfaces.bgPrimary,
        border = if (state.isSelected) null else BorderStroke(1.dp, ZashiColors.Surfaces.strokeSecondary),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        textColor = if (state.isSelected) ZashiColors.Surfaces.bgPrimary else ZashiColors.Text.textPrimary,
        reserveMinimumTouchTarget = true,
    )
}

/**
 * A cleared pool is collapsed to its header: nothing moves, so there is no amount to edit. A ticked one has the same
 * two-way field row as the Pay screen: typing in either field fills the other. The header toggles the pool. [message]
 * (the minimum or the too-large error) is the card's last line, left-aligned, as on iOS.
 */
@Composable
private fun PoolCard(
    state: TPQMigrationEditAmountState.PoolCardState,
    message: StringResource?,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = ZashiColors.Surfaces.bgPrimary,
        border =
            if (state.isIncluded) {
                BorderStroke(2.dp, ZashiColors.Text.textPrimary)
            } else {
                BorderStroke(1.dp, ZashiColors.Surfaces.strokeSecondary)
            },
    ) {
        Column(
            modifier =
                Modifier.padding(
                    start = 8.dp,
                    top = 4.dp,
                    end = 8.dp,
                    bottom = if (state.isIncluded || message != null) 16.dp else 4.dp
                )
        ) {
            PoolHeader(state)
            if (state.isIncluded) {
                Spacer(8.dp)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.amountLabel.getValue(),
                        style = ZashiTypography.textSm,
                        fontWeight = FontWeight.Medium,
                        color = ZashiColors.Text.textPrimary,
                    )
                    ZashiMaxChip(state = state.maxChip)
                }
                Spacer(6.dp)
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ZashiNumberTextField(
                        modifier = Modifier.weight(1f),
                        state = state.zecField,
                        keyboardOptions = keyboardOptions,
                        keyboardActions = keyboardActions,
                        prefix = { state.zecPrefixIcon.Compose() },
                    )
                    Spacer(4.dp)
                    state.convertIcon.Compose()
                    Spacer(4.dp)
                    ZashiNumberTextField(
                        modifier = Modifier.weight(1f),
                        state = state.fiatField,
                        keyboardOptions = keyboardOptions,
                        keyboardActions = keyboardActions,
                        prefix = {
                            Text(
                                text = state.fiatSymbol.getValue(),
                                style = ZashiTypography.textMd,
                                color = ZashiColors.Text.textPrimary,
                            )
                        },
                    )
                }
            }
            message?.let {
                Spacer(12.dp)
                Text(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    text = it.getValue(),
                    style = ZashiTypography.textXs,
                    color = ZashiColors.Inputs.ErrorDefault.hint,
                )
            }
        }
    }
}

/** The pool's name and spendable balance with its checkbox; tapping anywhere on it toggles the pool. */
@Composable
private fun PoolHeader(state: TPQMigrationEditAmountState.PoolCardState) {
    BaseListItem(
        leading = null,
        trailing = { ZashiCheckboxIndicator(state.isIncluded) },
        onClick = state.onIncludedClick,
        contentPadding = PaddingValues(8.dp),
        shape = RoundedCornerShape(12.dp),
    ) { modifier ->
        Column(modifier = modifier) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = state.name.getValue(),
                    style = ZashiTypography.textSm,
                    fontWeight = FontWeight.Medium,
                    color = ZashiColors.Text.textPrimary,
                )
                Spacer(4.dp)
                state.icon.Compose(
                    colorFilter = ColorFilter.tint(ZashiColors.Text.textPrimary),
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = state.spendable.getValue(),
                style = ZashiTypography.textXs,
                color =
                    if (state.isError) {
                        ZashiColors.Inputs.ErrorDefault.hint
                    } else {
                        ZashiColors.Text.textTertiary
                    },
            )
        }
    }
}

/** The note above the buttons in the error colour, as iOS shows it: a warning icon and the text. */
@Composable
private fun Warning(state: TPQMigrationEditAmountState.WarningState) {
    val color = ZashiColors.Text.textError
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        state.icon.Compose(
            colorFilter = ColorFilter.tint(color),
            modifier = Modifier.size(16.dp)
        )
        Text(
            modifier = Modifier.weight(1f),
            text = state.text.getValue(),
            style = ZashiTypography.textXs,
            color = color,
        )
    }
}

@Composable
private fun Moving(state: TPQMigrationEditAmountState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = state.moving.getValue(),
            style = ZashiTypography.textSm,
            color = ZashiColors.Text.textTertiary,
        )
        state.useFullBalanceButton?.let {
            ZashiTextButton(onClick = it.onClick) {
                Text(
                    text = it.text.getValue(),
                    style = ZashiTypography.textXs,
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = TextDecoration.Underline,
                    color = ZashiColors.Text.textPrimary,
                )
            }
        }
    }
}

@PreviewScreens
@Composable
private fun TPQMigrationEditAmountPreview() =
    ZcashTheme {
        TPQMigrationEditAmountView(TPQMigrationEditAmountState.preview)
    }

@PreviewScreens
@Composable
private fun TPQMigrationEditAmountSinglePoolPreview() =
    ZcashTheme {
        TPQMigrationEditAmountView(TPQMigrationEditAmountState.previewSinglePool)
    }

@PreviewScreens
@Composable
private fun TPQMigrationEditAmountErrorPreview() =
    ZcashTheme {
        TPQMigrationEditAmountView(TPQMigrationEditAmountState.previewError)
    }

@PreviewScreens
@Composable
private fun TPQMigrationEditAmountBelowMinimumPreview() =
    ZcashTheme {
        TPQMigrationEditAmountView(TPQMigrationEditAmountState.previewBelowMinimum)
    }

@PreviewScreens
@Composable
private fun TPQMigrationEditAmountTooLargePreview() =
    ZcashTheme {
        TPQMigrationEditAmountView(TPQMigrationEditAmountState.previewTooLarge)
    }
