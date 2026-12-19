package co.electriccoin.zcash.ui.screen.connectledger.verifyaddress

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.connectledger.common.LedgerErrorSheetState

data class LedgerVerifyAddressState(
    val title: StringResource,
    val message: StringResource,
    val addressLabel: StringResource,
    /**
     * The address the user compares with the Ledger's screen, in full: the one derived from the
     * exported viewing key, never the device's reply. Null until it is derived.
     */
    val address: StringResource?,
    val transparentAddressLabel: StringResource,
    /**
     * The transparent address the device shows next to [address], in full; null when the key has no
     * transparent component.
     */
    val transparentAddress: StringResource?,
    /**
     * Whether the device is being asked to show the address; the page then shows the waiting
     * indicator.
     */
    val isWaitingForDevice: Boolean,
    val primaryButton: ButtonState,
    val secondaryButton: ButtonState?,
    val errorSheet: LedgerErrorSheetState?,
    val permissionRequestNonce: Int,
    val enableBluetoothRequestNonce: Int,
    val back: BackNavigation,
) {
    companion object {
        private const val PREVIEW_ADDRESS =
            "u1l9f0l4348negsncgr9pxd9d3qaxagmqv3lnexcplmufpq7muffvfaue6ksevfvd7wrz7xrvn95rc5zjtn7ugkm" +
                "gh5rnxswmcj30y0pw52pn0zjvy38rn2esfgve64rj5pcmazxgpyuj"

        val previewWaiting =
            LedgerVerifyAddressState(
                title = stringRes("Check the Address on Your Ledger"),
                message =
                    stringRes(
                        "Your Ledger now shows this account's addresses. Compare each one with the addresses " +
                            "below, character by character."
                    ),
                addressLabel = stringRes("Private (Shielded) Address"),
                address = stringRes(PREVIEW_ADDRESS),
                transparentAddressLabel = stringRes("Public (Transparent) Address"),
                transparentAddress = stringRes("t1XVXWCvpMgBvUaed4XDqWtgQgJSu1Ghz7F"),
                isWaitingForDevice = true,
                primaryButton = ButtonState(stringRes("The Addresses Match"), isEnabled = false),
                secondaryButton = ButtonState(stringRes("They Don’t Match"), style = ButtonStyle.SECONDARY),
                errorSheet = null,
                permissionRequestNonce = 0,
                enableBluetoothRequestNonce = 0,
                back = BackNavigation.PredictiveBack {},
            )

        val previewApproved =
            previewWaiting.copy(
                isWaitingForDevice = false,
                primaryButton = ButtonState(stringRes("The Addresses Match")),
            )

        val previewError =
            previewWaiting.copy(
                isWaitingForDevice = false,
                primaryButton = ButtonState(stringRes("Try Again")),
                secondaryButton = null,
                errorSheet = LedgerErrorSheetState.preview,
            )
    }
}
