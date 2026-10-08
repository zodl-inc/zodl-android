package co.electriccoin.zcash.ui.screen.signkeystonetransaction

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Alignment.Companion.CenterHorizontally
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.common.compose.DisableScreenTimeout
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.component.BlankBgScaffold
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.QrCodeDefaults
import co.electriccoin.zcash.ui.design.component.ZashiBadge
import co.electriccoin.zcash.ui.design.component.ZashiBadgeDefaults
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiButtonDefaults
import co.electriccoin.zcash.ui.design.component.ZashiQr
import co.electriccoin.zcash.ui.design.component.ZashiQrDefaults
import co.electriccoin.zcash.ui.design.component.ZashiSmallTopAppBar
import co.electriccoin.zcash.ui.design.component.ZashiTopAppBarBackNavigation
import co.electriccoin.zcash.ui.design.component.listitem.BaseListItem
import co.electriccoin.zcash.ui.design.component.listitem.ZashiListItemDefaults
import co.electriccoin.zcash.ui.design.component.rememberZashiFrostState
import co.electriccoin.zcash.ui.design.component.zashiFrostSource
import co.electriccoin.zcash.ui.design.component.zashiFrostedFooter
import co.electriccoin.zcash.ui.design.component.zashiFrostedHeader
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.dimensions.ZashiDimensions
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.scaffoldPadding
import co.electriccoin.zcash.ui.design.util.stringRes
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun SignKeystoneTransactionView(state: SignKeystoneTransactionState) {
    DisableScreenTimeout()
    val hazeState = rememberZashiFrostState()
    BlankBgScaffold(
        topBar = {
            ZashiSmallTopAppBar(
                title = state.barTitle.getValue(),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .zashiFrostedHeader(hazeState),
                colors =
                    ZcashTheme.colors.topAppBarColors.copyColors(
                        containerColor = Color.Transparent
                    ),
                navigationAction = {
                    ZashiTopAppBarBackNavigation(onBack = state.back.onBack)
                }
            )
        },
        bottomBar = {
            BottomSection(
                state = state,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .zashiFrostedFooter(hazeState)
                        .padding(horizontal = ZashiDimensions.Spacing.spacing3xl)
                        .padding(horizontal = ZashiDimensions.Spacing.spacingMd)
                        .padding(bottom = ZashiDimensions.Spacing.spacingMd)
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
                        .padding(horizontal = ZashiDimensions.Spacing.spacingMd)
            ) {
                ZashiAccountInfoListItem(
                    modifier = Modifier.fillMaxWidth(),
                    state = state.accountInfo,
                    badgeText = state.badgeText
                )
                Spacer(Modifier.height(32.dp))
                QrContent(state)
                Spacer(Modifier.height(32.dp))
                Text(
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    text = state.title.getValue(),
                    style = ZashiTypography.textMd,
                    fontWeight = FontWeight.Medium,
                    color = ZashiColors.Text.textPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    text = state.subtitle.getValue(),
                    style = ZashiTypography.textSm,
                    color = ZashiColors.Text.textTertiary
                )
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun ZashiAccountInfoListItem(
    state: ZashiAccountInfoListItemState,
    badgeText: co.electriccoin.zcash.ui.design.util.StringResource,
    modifier: Modifier = Modifier,
) {
    val color = ZashiListItemDefaults.secondaryColors()

    BaseListItem(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        leading = {
            Image(
                modifier = it.size(40.dp),
                painter = painterResource(state.icon),
                contentDescription = state.title.getValue()
            )
        },
        content = {
            ZashiListItemDefaults.ContentItem(
                modifier = it,
                text = state.title.getValue(),
                subtitle = state.subtitle.getValue().let(::AnnotatedString),
                titleIcons = persistentListOf(),
                isEnabled = true
            )
        },
        trailing = {
            ZashiBadge(
                text = badgeText.getValue(),
                colors = ZashiBadgeDefaults.hyperBlueColors()
            )
        },
        border = BorderStroke(1.dp, color.borderColor),
        onClick = null
    )
}

@Composable
private fun ColumnScope.QrContent(ksState: SignKeystoneTransactionState) {
    if (ksState.qrData != null) {
        ZashiQr(
            state = ksState.toQrState(),
            modifier = Modifier.align(CenterHorizontally),
            colors =
                QrCodeDefaults.colors(
                    background = Color.White,
                    foreground = Color.Black
                )
        )
    } else {
        // Encoding the transaction/batch into its first animated-QR part (createKeystoneProposalPCZTEncoder,
        // called from init{}) can take a while for a large proposal, with no progress feedback across
        // that boundary — previously this left the screen looking broken (title/buttons rendered,
        // QR area silently blank) until it suddenly appeared. Same size as the QR itself so nothing
        // shifts once qrData arrives.
        Box(
            modifier = Modifier.align(CenterHorizontally).size(ZashiQrDefaults.width),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = ZashiColors.Text.textPrimary)
        }
    }
    LaunchedEffect(ksState.qrData) {
        if (ksState.qrData != null) {
            delay(100.milliseconds)
            ksState.generateNextQrCode()
        }
    }
}

@Composable
private fun BottomSection(
    state: SignKeystoneTransactionState,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
    ) {
        if (state.secondaryButton != null) {
            ZashiButton(
                modifier = Modifier.fillMaxWidth(),
                state = state.secondaryButton,
                defaultPrimaryColors = ZashiButtonDefaults.secondaryColors()
            )
            Spacer(Modifier.height(8.dp))
        }
        ZashiButton(
            modifier = Modifier.fillMaxWidth(),
            state = state.negativeButton,
            defaultPrimaryColors = ZashiButtonDefaults.destructive1Colors()
        )
        Spacer(Modifier.height(8.dp))
        ZashiButton(
            modifier = Modifier.fillMaxWidth(),
            state = state.positiveButton
        )
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.systemBars))
    }
}

@PreviewScreens
@Composable
private fun Preview() =
    ZcashTheme {
        SignKeystoneTransactionView(
            state =
                SignKeystoneTransactionState(
                    barTitle = stringRes("Sign Transaction"),
                    title = stringRes("Scan with your Keystone wallet"),
                    subtitle = stringRes("After you have signed with Keystone, tap on the Get Signature button below."),
                    accountInfo =
                        ZashiAccountInfoListItemState(
                            icon = R.drawable.ic_item_keystone,
                            title = stringRes("title"),
                            subtitle = stringRes("subtitle"),
                        ),
                    badgeText = stringRes("Hardware"),
                    generateNextQrCode = {},
                    qrData = "tralala",
                    secondaryButton = null,
                    positiveButton = ButtonState(stringRes("Get Signature")),
                    negativeButton = ButtonState(stringRes("Reject")),
                    back = BackNavigation.BackHandler {},
                )
        )
    }

@PreviewScreens
@Composable
private fun DebugPreview() =
    ZcashTheme {
        SignKeystoneTransactionView(
            state =
                SignKeystoneTransactionState(
                    barTitle = stringRes("Sign Transaction"),
                    title = stringRes("Scan with your Keystone wallet"),
                    subtitle = stringRes("After you have signed with Keystone, tap on the Get Signature button below."),
                    accountInfo =
                        ZashiAccountInfoListItemState(
                            icon = R.drawable.ic_item_keystone,
                            title = stringRes("title"),
                            subtitle = stringRes("subtitle"),
                        ),
                    badgeText = stringRes("Hardware"),
                    generateNextQrCode = {},
                    qrData = "tralala",
                    secondaryButton = ButtonState(stringRes("Share PCZT")),
                    positiveButton = ButtonState(stringRes("Get Signature")),
                    negativeButton = ButtonState(stringRes("Reject")),
                    back = BackNavigation.BackHandler {},
                )
        )
    }
