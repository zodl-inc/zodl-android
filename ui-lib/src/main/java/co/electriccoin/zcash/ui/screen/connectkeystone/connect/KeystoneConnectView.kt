package co.electriccoin.zcash.ui.screen.connectkeystone.connect

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.BlankBgScaffold
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiIconButton
import co.electriccoin.zcash.ui.design.component.ZashiSmallTopAppBar
import co.electriccoin.zcash.ui.design.component.ZashiTopAppBarCloseNavigation
import co.electriccoin.zcash.ui.design.component.listitem.ZashiListItem
import co.electriccoin.zcash.ui.design.component.rememberZashiFrostState
import co.electriccoin.zcash.ui.design.component.zashiFrostSource
import co.electriccoin.zcash.ui.design.component.zashiFrostedHeader
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.scaffoldPadding

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectKeystoneView(state: KeystoneConnectState) {
    val hazeState = rememberZashiFrostState()
    BlankBgScaffold(
        topBar = {
            ZashiSmallTopAppBar(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .zashiFrostedHeader(hazeState),
                navigationAction = {
                    ZashiTopAppBarCloseNavigation(state.back.onBack)
                },
                regularActions = {
                    ZashiIconButton(
                        state =
                            IconButtonState(
                                icon = co.electriccoin.zcash.ui.design.R.drawable.ic_info,
                                onClick = state.onViewKeystoneTutorialClicked,
                            ),
                        modifier = Modifier.size(40.dp),
                    )
                    Spacer(Modifier.width(20.dp))
                },
                colors =
                    ZcashTheme.colors.topAppBarColors.copyColors(
                        containerColor = Color.Transparent
                    ),
            )
        }
    ) {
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
                        .scaffoldPadding(it)
            ) {
                HeaderSection()
                Spacer(Modifier.height(24.dp))
                HowToConnectSection()
                Spacer(Modifier.height(28.dp))
                Spacer(Modifier.weight(1f))
                BottomSection(state)
            }
        }
    }
}

@Composable
private fun BottomSection(state: KeystoneConnectState) {
    Column {
        ZashiButton(
            modifier = Modifier.fillMaxWidth().testTag(KeystoneConnectTag.READY_TO_SCAN),
            text = stringResource(R.string.keystone_addHWWallet_readyToScan),
            onClick = state.onContinueClick
        )
    }
}

@Composable
private fun HowToConnectSection() {
    val listItemContentPadding = PaddingValues(top = 8.dp, end = 20.dp, bottom = 8.dp)
    Column {
        Text(
            stringResource(R.string.keystone_addHWWallet_howTo),
            style = ZashiTypography.textLg,
            color = ZashiColors.Text.textPrimary,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        ZashiListItem(
            title = stringResource(R.string.keystone_addHWWallet_step1),
            contentPadding = listItemContentPadding,
            icon = imageRes(R.drawable.ic_connect_keystone_1)
        )
        ZashiListItem(
            title = stringResource(R.string.keystone_addHWWallet_step2),
            contentPadding = listItemContentPadding,
            icon = imageRes(R.drawable.ic_connect_keystone_2)
        )
        ZashiListItem(
            title = stringResource(R.string.keystone_addHWWallet_step3),
            contentPadding = listItemContentPadding,
            icon = imageRes(R.drawable.ic_connect_keystone_3)
        )
        ZashiListItem(
            title = stringResource(R.string.keystone_addHWWallet_step4),
            contentPadding = listItemContentPadding,
            icon = imageRes(R.drawable.ic_connect_keystone_4)
        )
    }
}

@Composable
private fun HeaderSection(
    // state: ConnectKeystoneState,
) {
    Column {
        Image(
            modifier = Modifier.height(32.dp),
            painter = painterResource(co.electriccoin.zcash.ui.design.R.drawable.image_keystone),
            contentDescription = null
        )
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.hwWallet_connect),
            style = ZashiTypography.header6,
            color = ZashiColors.Text.textPrimary,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            buildAnnotatedString {
                append(stringResource(R.string.keystone_addHWWallet_scan))
                // appendLine()
                // appendLine()
                // withLink(
                //     LinkAnnotation.Clickable("CLICKABLE") { state.onViewKeystoneTutorialClicked() }
                // ) {
                //     withStyle(
                //         style =
                //             ZashiTypography.textSm
                //                 .copy(
                //                     textDecoration = TextDecoration.Underline,
                //                     fontWeight = FontWeight.SemiBold,
                //                     color = HyperBlue.`700` orDark HyperBlue.`400`,
                //                 )
                //                 .toSpanStyle()
                //     ) {
                //         append(stringResource(R.string.keystone_addHWWallet_tutorial))
                //     }
                // }
            },
            style = ZashiTypography.textSm,
            color = ZashiColors.Text.textTertiary,
        )
    }
}

@PreviewScreens
@Composable
private fun ConnectKeystoneViewPreview() =
    ZcashTheme {
        ConnectKeystoneView(
            state =
                KeystoneConnectState(
                    back = BackNavigation.PredictiveBack {},
                    onContinueClick = {},
                    onViewKeystoneTutorialClicked = {},
                )
        )
    }
