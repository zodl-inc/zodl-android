package co.electriccoin.zcash.ui.screen.tpqmigration.selectfunds

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.component.BlankBgScaffold
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiCheckboxIndicator
import co.electriccoin.zcash.ui.design.component.ZashiIconButton
import co.electriccoin.zcash.ui.design.component.ZashiSmallTopAppBar
import co.electriccoin.zcash.ui.design.component.ZashiTopAppBarBackNavigation
import co.electriccoin.zcash.ui.design.component.listitem.BaseListItem
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.dimensions.ZashiDimensions
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.Compose
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.scaffoldPadding
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Serializable
data object TPQMigrationSelectFundsArgs

@Composable
fun TPQMigrationSelectFundsScreen() {
    val vm = koinViewModel<TPQMigrationSelectFundsVM>()
    val state by vm.state.collectAsStateWithLifecycle()
    BackHandler(state != null) { state?.onBack?.invoke() }
    state?.let { TPQMigrationSelectFundsView(it) }
}

@Composable
fun TPQMigrationSelectFundsView(state: TPQMigrationSelectFundsState) {
    BlankBgScaffold(
        topBar = {
            ZashiSmallTopAppBar(
                title = state.appBarTitle.getValue(),
                modifier = Modifier.fillMaxWidth(),
                colors = ZcashTheme.colors.topAppBarColors.copyColors(containerColor = Color.Transparent),
                navigationAction = { ZashiTopAppBarBackNavigation(onBack = state.onBack) },
                regularActions = {
                    ZashiIconButton(state.helpButton)
                    Spacer(20.dp)
                },
            )
        },
        bottomBar = { Actions(state) }
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .scaffoldPadding(padding),
        ) {
            Text(
                text = state.title.getValue(),
                style = ZashiTypography.header6,
                fontWeight = FontWeight.SemiBold,
                color = ZashiColors.Text.textPrimary,
            )
            Spacer(4.dp)
            Text(
                text = state.subtitle.getValue(),
                style = ZashiTypography.textSm,
                color = ZashiColors.Text.textPrimary,
            )
            Spacer(24.dp)
            listOfNotNull(state.transparent, state.shielded).forEachIndexed { index, card ->
                if (index > 0) Spacer(12.dp)
                PoolCard(card)
            }
            Spacer(24.dp)
            SummaryRow(state.totalLabel.getValue(), state.total.getValue())
            Spacer(12.dp)
            SummaryRow(state.sendToLabel.getValue(), state.sendTo.getValue())
        }
    }
}

/** The notes and the Review button, pinned to the bottom of the screen above the system gesture bar. */
@Composable
private fun Actions(state: TPQMigrationSelectFundsState) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ZashiDimensions.Spacing.spacing3xl)
    ) {
        state.notes.forEach {
            Note(it)
            Spacer(12.dp)
        }
        Spacer(12.dp)
        ZashiButton(state = state.reviewButton, modifier = Modifier.fillMaxWidth())
        Spacer(16.dp)
        androidx.compose.foundation.layout
            .Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.systemBars))
    }
}

/** A warning note uses the error colour, as iOS does; any other note the tertiary text colour. */
@Composable
private fun Note(state: TPQMigrationNoteState) {
    val color = if (state.isWarning) ZashiColors.Text.textError else ZashiColors.Text.textTertiary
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

/**
 * A pool card. The card toggles the pool; the Edit Amount button in its trailing slot is a tap target of its own. A
 * dimmed card greys its icon with its text.
 */
@Composable
private fun PoolCard(state: TPQMigrationPoolCardState) {
    val textColor = if (state.isDimmed) ZashiColors.Text.textSecondary else ZashiColors.Text.textPrimary
    BaseListItem(
        modifier = Modifier.fillMaxWidth(),
        leading = null,
        trailing = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                state.editAmountButton?.let {
                    ZashiButton(
                        state = it,
                        minHeight = EDIT_AMOUNT_MIN_HEIGHT,
                        reserveMinimumTouchTarget = true,
                        style = ZashiTypography.textSm,
                    )
                }
                ZashiCheckboxIndicator(state.isChecked)
            }
        },
        onClick = state.onClick,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = CARD_VERTICAL_PADDING),
        shape = RoundedCornerShape(ZashiDimensions.Radius.radiusXl),
        color = ZashiColors.Surfaces.bgPrimary,
        border =
            if (state.isChecked) {
                BorderStroke(2.dp, ZashiColors.Text.textPrimary)
            } else {
                BorderStroke(1.dp, ZashiColors.Surfaces.strokeSecondary)
            },
    ) { modifier ->
        Column(
            modifier = modifier.heightIn(min = CARD_MIN_HEIGHT - CARD_VERTICAL_PADDING * 2),
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.title.getValue(),
                    style = ZashiTypography.textSm,
                    fontWeight = FontWeight.Medium,
                    color = textColor,
                )
                state.icon.Compose(
                    colorFilter = ColorFilter.tint(textColor),
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = state.amount.getValue(),
                style = ZashiTypography.textLg,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
            )
            state.caption?.let {
                Text(
                    text = it.getValue(),
                    style = ZashiTypography.textXs,
                    color = ZashiColors.Text.textTertiary,
                )
            }
        }
    }
}

/**
 * Figma's card height. The minimum is set on the content inside the padding, so a card without a caption keeps its
 * content and checkbox vertically centred.
 */
private val CARD_MIN_HEIGHT = 84.dp

private val CARD_VERTICAL_PADDING = 12.dp

/**
 * The compact height of the Edit Amount button (Figma: secondary xs button). The button reserves a 48 dp slot around
 * it, so a tap just above or below it reaches the button, not the card, and does not untick the pool.
 */
private val EDIT_AMOUNT_MIN_HEIGHT = 32.dp

@Composable
private fun SummaryRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = ZashiTypography.textSm, color = ZashiColors.Text.textTertiary)
        Text(
            text = value,
            style = ZashiTypography.textSm,
            fontWeight = FontWeight.Medium,
            color = ZashiColors.Text.textPrimary
        )
    }
}

@PreviewScreens
@Composable
private fun TPQMigrationSelectFundsPreview() =
    ZcashTheme {
        TPQMigrationSelectFundsView(TPQMigrationSelectFundsState.preview)
    }

@PreviewScreens
@Composable
private fun TPQMigrationSelectFundsBothCheckedPreview() =
    ZcashTheme {
        TPQMigrationSelectFundsView(TPQMigrationSelectFundsState.previewBothChecked)
    }

@PreviewScreens
@Composable
private fun TPQMigrationSelectFundsAfterDonePreview() =
    ZcashTheme {
        TPQMigrationSelectFundsView(TPQMigrationSelectFundsState.previewAfterDone)
    }
