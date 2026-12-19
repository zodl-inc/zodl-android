package co.electriccoin.zcash.ui.screen.connectledger.verifyaddress

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ledger.R
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiTopAppBarBackNavigation
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.screen.connectledger.common.LedgerCallout
import co.electriccoin.zcash.ui.screen.connectledger.common.LedgerErrorSheet
import co.electriccoin.zcash.ui.screen.connectledger.common.LedgerStepLayout
import co.electriccoin.zcash.ui.screen.connectledger.common.LedgerWaitingIndicator

/**
 * The address check of a Ledger pairing (MOB-3000): the addresses the Ledger should be showing, in
 * full and never shortened, so the user can compare every character with the device's screen. While
 * the device is asked, the waiting indicator sits under them; the callout says to continue only if
 * they appeared on the Ledger itself. The back arrow drops the pairing.
 */
@Composable
fun LedgerVerifyAddressView(state: LedgerVerifyAddressState) {
    LedgerStepLayout(
        navigationAction = { ZashiTopAppBarBackNavigation(state.back.onBack) },
        step = 4,
        title = state.title.getValue(),
        description = state.message.getValue(),
        descriptionColor = ZashiColors.Text.textPrimary,
        bottomButton = {
            ZashiButton(
                state = state.primaryButton,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag(LedgerVerifyAddressTag.PRIMARY_BTN),
            )
            state.secondaryButton?.let {
                Spacer(12.dp)
                ZashiButton(
                    state = it,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag(LedgerVerifyAddressTag.SECONDARY_BTN),
                )
            }
        },
        callout = {
            LedgerCallout(
                title = stringResource(R.string.ledger_verify_callout_title),
                text = stringResource(R.string.ledger_verify_callout_message),
            )
        },
    ) {
        state.address?.let {
            LedgerAddressBox(
                label = state.addressLabel.getValue(),
                address = it.getValue(),
                tag = LedgerVerifyAddressTag.ADDRESS,
            )
        }
        state.transparentAddress?.let {
            Spacer(16.dp)
            LedgerAddressBox(
                label = state.transparentAddressLabel.getValue(),
                address = it.getValue(),
                tag = LedgerVerifyAddressTag.TRANSPARENT_ADDRESS,
            )
        }
        if (state.isWaitingForDevice) {
            Spacer(24.dp)
            LedgerWaitingIndicator(
                title = stringResource(R.string.ledger_verify_waiting_title),
                subtitle = stringResource(R.string.ledger_verify_waiting_subtitle),
                modifier = Modifier.testTag(LedgerVerifyAddressTag.WAITING_INDICATOR),
            )
        }
    }

    LedgerErrorSheet(state.errorSheet)
}

/**
 * An address in full, never shortened, in a monospace face so the user can compare every character.
 */
@Composable
private fun ColumnScope.LedgerAddressBox(
    label: String,
    address: String,
    tag: String,
) {
    Text(
        text = label,
        style = ZashiTypography.textSm,
        color = ZashiColors.Text.textTertiary,
        fontWeight = FontWeight.Medium,
    )
    Spacer(6.dp)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(ZashiColors.Surfaces.bgSecondary, RoundedCornerShape(12.dp))
                .border(1.dp, ZashiColors.Surfaces.strokeSecondary, RoundedCornerShape(12.dp))
                .padding(16.dp),
    ) {
        Text(
            text = address,
            style = ZashiTypography.textMd,
            fontFamily = FontFamily.Monospace,
            color = ZashiColors.Text.textPrimary,
            modifier = Modifier.testTag(tag),
        )
    }
}

@PreviewScreens
@Composable
private fun WaitingPreview() =
    ZcashTheme {
        LedgerVerifyAddressView(state = LedgerVerifyAddressState.previewWaiting)
    }

@PreviewScreens
@Composable
private fun ApprovedPreview() =
    ZcashTheme {
        LedgerVerifyAddressView(state = LedgerVerifyAddressState.previewApproved)
    }

@PreviewScreens
@Composable
private fun ErrorPreview() =
    ZcashTheme {
        LedgerVerifyAddressView(state = LedgerVerifyAddressState.previewError)
    }
