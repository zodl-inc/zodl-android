package co.electriccoin.zcash.ui.screen.voting.tallying

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.common.appbar.ZashiTopAppBarTags
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.component.BlankBgScaffold
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.component.VerticalSpacer
import co.electriccoin.zcash.ui.design.component.ZashiSmallTopAppBar
import co.electriccoin.zcash.ui.design.component.ZashiTopAppBarBackNavigation
import co.electriccoin.zcash.ui.design.component.rememberZashiFrostState
import co.electriccoin.zcash.ui.design.component.zashiFrostSource
import co.electriccoin.zcash.ui.design.component.zashiFrostedHeader
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.dimensions.ZashiDimensions
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.scaffoldPadding
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.R as UiR

@Composable
fun VoteTallyingView(state: VoteTallyingState) {
    val hazeState = rememberZashiFrostState()
    BlankBgScaffold(
        topBar = {
            ZashiSmallTopAppBar(
                title = stringRes(UiR.string.coinVote_common_governanceTitle).getValue(),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .zashiFrostedHeader(hazeState),
                navigationAction = {
                    ZashiTopAppBarBackNavigation(
                        onBack = state.back.onBack,
                        modifier = Modifier.testTag(ZashiTopAppBarTags.BACK)
                    )
                },
                colors = ZcashTheme.colors.topAppBarColors.copyColors(containerColor = Color.Transparent)
            )
        },
        content = { padding ->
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
                            .scaffoldPadding(
                                paddingValues = padding,
                                top = padding.calculateTopPadding() + ZashiDimensions.Spacing.spacingLg
                            ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    VerticalSpacer(ZashiDimensions.Spacing.spacingXl)

                    Box(
                        modifier = Modifier.size(72.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            shape = CircleShape,
                            color =
                                ZashiColors.Btns.Primary.btnPrimaryBg
                                    .copy(alpha = 0.12f)
                        ) {}
                        Icon(
                            painter = painterResource(R.drawable.ic_info),
                            contentDescription = null,
                            tint = ZashiColors.Btns.Primary.btnPrimaryBg,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    VerticalSpacer(24.dp)
                    Text(
                        text = stringRes(UiR.string.coinVote_tallying_titleInProgress).getValue(),
                        style = ZashiTypography.header6,
                        color = ZashiColors.Text.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )

                    VerticalSpacer(12.dp)
                    Text(
                        text = stringRes(UiR.string.coinVote_tallying_bodyInProgress).getValue(),
                        style = ZashiTypography.textMd,
                        color = ZashiColors.Text.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    )

                    VerticalSpacer(16.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = ZashiColors.Btns.Primary.btnPrimaryBg,
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = stringRes(UiR.string.coinVote_tallying_status).getValue(),
                            style = ZashiTypography.textSm,
                            color = ZashiColors.Text.textTertiary,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    VerticalSpacer(24.dp)
                    Surface(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = ZashiDimensions.Spacing.spacingMd)
                                .border(
                                    width = 1.dp,
                                    color = ZashiColors.Surfaces.strokeSecondary,
                                    shape = RoundedCornerShape(14.dp)
                                ),
                        shape = RoundedCornerShape(14.dp),
                        color = ZashiColors.Surfaces.bgPrimary,
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            DetailRow(
                                label = stringRes(UiR.string.coinVote_tallying_detailRound),
                                value = state.roundTitle.getValue()
                            )
                            DetailRow(
                                label = stringRes(UiR.string.coinVote_tallying_detailEnded),
                                value = state.endedLabel.getValue()
                            )
                            DetailRow(
                                label = stringRes(UiR.string.coinVote_tallying_detailProposals),
                                value = state.proposalCount.getValue()
                            )
                        }
                    }

                    VerticalSpacer(ZashiDimensions.Spacing.spacingXl)
                }
            }
        }
    )
}

@Composable
private fun DetailRow(
    label: StringResource,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label.getValue(),
            style = ZashiTypography.textSm,
            color = ZashiColors.Text.textTertiary,
            fontWeight = FontWeight.Medium
        )
        Spacer(1f)
        Text(
            text = value,
            style = ZashiTypography.textSm,
            color = ZashiColors.Text.textPrimary,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@PreviewScreens
@Composable
private fun VoteTallyingPreview() =
    ZcashTheme { VoteTallyingView(VoteTallyingState.preview) }
