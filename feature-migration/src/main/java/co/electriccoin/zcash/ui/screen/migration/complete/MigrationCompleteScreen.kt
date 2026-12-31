@file:Suppress("TooManyFunctions")

package co.electriccoin.zcash.ui.screen.migration.complete

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.BlankBgScaffold
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.CircularScreenProgressIndicator
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiButtonDefaults
import co.electriccoin.zcash.ui.design.component.ZashiIconButton
import co.electriccoin.zcash.ui.design.component.ZashiSmallTopAppBar
import co.electriccoin.zcash.ui.design.component.rememberZashiFrostState
import co.electriccoin.zcash.ui.design.component.zashiFrostSource
import co.electriccoin.zcash.ui.design.component.zashiFrostedHeader
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.ScreenBack
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.scaffoldPadding
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.common.LceRenderer
import co.electriccoin.zcash.ui.screen.common.PrivacyDisclaimerCard
import co.electriccoin.zcash.ui.screen.migration.component.MigrationFailureBottomSheet
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import co.electriccoin.zcash.ui.design.R as DesignR

@Composable
fun MigrationCompleteScreen(args: MigrationCompleteArgs) {
    val vm = koinViewModel<MigrationCompleteVM> { parametersOf(args) }
    val state by vm.state.collectAsStateWithLifecycle()
    ScreenBack(state.content?.back)
    LceRenderer(
        state = state,
        loading = { isLoading -> if (isLoading && state.content == null) CircularScreenProgressIndicator() },
    ) { MigrationCompleteView(it) }
}

@Serializable
data class MigrationCompleteArgs(
    val isResidueOnly: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MigrationCompleteView(state: MigrationCompleteState) {
    val hazeState = rememberZashiFrostState()
    BlankBgScaffold(
        topBar = {
            ZashiSmallTopAppBar(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .zashiFrostedHeader(hazeState),
                colors =
                    ZcashTheme.colors.topAppBarColors.copyColors(
                        containerColor = Color.Transparent
                    ),
                // The "?" opens the lock explainer as pure information. It's only meaningful while
                // there's an unlocked residue that can still be locked, so it's hidden once the
                // balance is locked or when there's no residual dust at all.
                regularActions = {
                    if (state.remainder != null && !state.remainder.isLocked) {
                        ZashiIconButton(
                            state =
                                IconButtonState(
                                    icon = R.drawable.ic_help,
                                    onClick = state.onHelp,
                                ),
                            modifier = Modifier.size(40.dp),
                        )
                        Spacer(Modifier.width(20.dp))
                    }
                },
            )
        },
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
                        .scaffoldPadding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.weight(1f))
                Image(
                    painter = painterResource(co.electriccoin.zcash.migration.R.drawable.ic_migration_complete),
                    contentDescription = null,
                    modifier = Modifier.size(52.dp),
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    text = state.title.getValue(),
                    style = ZashiTypography.header5,
                    fontWeight = FontWeight.SemiBold,
                    color = ZashiColors.Text.textPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = state.subtitle.getValue(),
                    style = ZashiTypography.textSm,
                    color = ZashiColors.Text.textTertiary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                SummaryCard(state.summary)
                Spacer(Modifier.weight(1f))
                when {
                    state.remainder == null -> {
                        ZashiButton(
                            state =
                                ButtonState(
                                    text = stringRes(DesignR.string.migration_common_gotIt),
                                    onClick = state.onDone
                                ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    state.remainder.isLocked -> {
                        Spacer(Modifier.height(20.dp))
                        LockedDisclaimer(state.remainder)
                        Spacer(Modifier.height(24.dp))
                        ZashiButton(
                            state =
                                ButtonState(
                                    text = stringRes(DesignR.string.migration_common_gotIt),
                                    onClick = state.onDone
                                ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    else -> {
                        Spacer(Modifier.height(20.dp))
                        PrivacyDisclaimerCard(
                            title = state.remainder.offeredTitle.getValue(),
                            body = state.remainder.offeredBody.getValue(),
                        )
                        Spacer(Modifier.height(24.dp))
                        ZashiButton(
                            state =
                                ButtonState(
                                    text =
                                        stringRes(
                                            if (state.isMigrating) {
                                                DesignR.string.migrationComplete_migrating
                                            } else {
                                                DesignR.string.migrationComplete_migrateAnyway
                                            }
                                        ),
                                    onClick = state.onMigrateAnyway,
                                    isEnabled = !state.isMigrating && !state.isLocking,
                                    isLoading = state.isMigrating,
                                ),
                            modifier = Modifier.fillMaxWidth(),
                            defaultPrimaryColors =
                                ZashiButtonDefaults.secondaryColors(
                                    contentColor = ZashiColors.Utility.WarningYellow.utilityOrange700,
                                    borderColor = ZashiColors.Utility.WarningYellow.utilityOrange300,
                                ),
                        )
                        Spacer(Modifier.height(8.dp))
                        ZashiButton(
                            state =
                                ButtonState(
                                    text =
                                        stringRes(
                                            if (state.isLocking) {
                                                DesignR.string.migrationComplete_lockingBalance
                                            } else {
                                                DesignR.string.migrationComplete_lockBalance
                                            }
                                        ),
                                    onClick = state.onLockBalance,
                                    isEnabled = !state.isMigrating && !state.isLocking,
                                    isLoading = state.isLocking,
                                ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
    MigrationFailureBottomSheet(state.failureSheet)
}

@Composable
private fun SummaryCard(rows: List<MigrationCompleteSummaryRowState>) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(ZashiColors.Surfaces.bgSecondary)
                .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        rows.forEach { row ->
            SummaryRow(label = row.label.getValue(), value = row.value.getValue())
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = ZashiTypography.textSm,
            color = ZashiColors.Text.textTertiary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = ZashiTypography.textSm,
            fontWeight = FontWeight.Medium,
            color = ZashiColors.Text.textPrimary,
        )
    }
}

@Composable
private fun LockedDisclaimer(state: MigrationCompleteRemainderState) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(ZashiColors.Surfaces.bgSecondary)
                .padding(16.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = state.lockedTitle.getValue(),
                style = ZashiTypography.textSm,
                fontWeight = FontWeight.Medium,
                color = ZashiColors.Text.textPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = state.lockedBody.getValue(),
                style = ZashiTypography.textSm,
                color = ZashiColors.Text.textTertiary,
            )
        }
        Spacer(Modifier.width(12.dp))
        Icon(
            painter = painterResource(co.electriccoin.zcash.ui.design.R.drawable.ic_info),
            contentDescription = null,
            tint = ZashiColors.Text.textTertiary,
            modifier = Modifier.size(16.dp),
        )
    }
}

@PreviewScreens
@Composable
private fun PreviewWithDust() =
    ZcashTheme {
        MigrationCompleteView(state = MigrationCompleteState.preview)
    }

@PreviewScreens
@Composable
private fun PreviewWithLockedDust() =
    ZcashTheme {
        MigrationCompleteView(state = MigrationCompleteState.previewLocked)
    }

@PreviewScreens
@Composable
private fun PreviewNoDust() =
    ZcashTheme {
        MigrationCompleteView(state = MigrationCompleteState.previewNoRemainder)
    }

@PreviewScreens
@Composable
private fun PreviewResidueOnly() =
    ZcashTheme {
        MigrationCompleteView(state = MigrationCompleteState.previewResidueOnly)
    }

@PreviewScreens
@Composable
private fun PreviewSapling() =
    ZcashTheme {
        MigrationCompleteView(state = MigrationCompleteState.previewSapling)
    }

@PreviewScreens
@Composable
private fun PreviewSaplingLocked() =
    ZcashTheme {
        MigrationCompleteView(state = MigrationCompleteState.previewSaplingLocked)
    }
