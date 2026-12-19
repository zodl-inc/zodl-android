package co.electriccoin.zcash.ui.screen.signledgertransaction

import androidx.annotation.DrawableRes
import co.electriccoin.zcash.ledger.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.connectledger.common.LedgerDeviceItemState
import co.electriccoin.zcash.ui.screen.connectledger.common.LedgerErrorContentState

/**
 * The sheet a Ledger signing session runs under. Its title is the same in every phase, and
 * [cancelButton] is there in every phase; the sheet draws it in the destructive colours.
 */
data class LedgerSignSheetState(
    val content: LedgerSignContent,
    val cancelButton: ButtonState,
    /**
     * Bumped whenever the view model wants the screen to launch the runtime permission request
     * again; the screen keys its request effect on it.
     */
    val permissionRequestNonce: Int,
    /**
     * Bumped whenever the view model wants the screen to launch the system dialog that turns
     * Bluetooth on; the screen keys its launch effect on it.
     */
    val enableBluetoothRequestNonce: Int,
    override val back: BackNavigation = BackNavigation.BackHandler {},
) : ModalBottomSheetState {
    companion object {
        private val previewCancel = ButtonState(stringRes("Cancel Transaction"))

        private val previewBodyBeforeReview = stringRes("Keep your Ledger unlocked and nearby.")

        private val previewBodyReview = stringRes("Confirm the transaction on your Ledger device.")

        val previewScanning =
            LedgerSignSheetState(
                content =
                    LedgerSignContent.Progress(
                        body = previewBodyBeforeReview,
                        status = stringRes("Looking for your Ledger"),
                    ),
                cancelButton = previewCancel,
                permissionRequestNonce = 0,
                enableBluetoothRequestNonce = 0,
            )

        val previewOpeningZcashApp =
            previewScanning.copy(
                content =
                    LedgerSignContent.Progress(
                        body = previewBodyBeforeReview,
                        status = stringRes("Open the Zcash app on your Ledger"),
                    ),
            )

        val previewAwaitingReview =
            previewScanning.copy(
                content =
                    LedgerSignContent.Progress(
                        body = previewBodyReview,
                        status = stringRes("Check and approve on your Ledger"),
                    ),
            )

        val previewAwaitingReviewWithRecipient =
            previewScanning.copy(
                content =
                    LedgerSignContent.Progress(
                        body = previewBodyReview,
                        status = stringRes("Check and approve on your Ledger"),
                        recipient =
                            LedgerSignRecipient(
                                title = stringRes("Recipient"),
                                address =
                                    "u1qpatys4zruk99pg59gcscrt7y6akvl9vrhcfyhm9yxvxz7h3kqhdykchyrljqsh2r5kfpx0vg6yvc" +
                                        "9uzfqcqv0yncwq7wvkd5vgzx6mv4c3cxn7w4d7c9vzxv3qwkz9hwzs2k6vq8fpj4xn5s7uvgnrp0",
                                hint = stringRes("Check that the whole address on your Ledger matches this one."),
                            ),
                    ),
            )

        val previewDevices =
            previewScanning.copy(
                content =
                    LedgerSignContent.Devices(
                        body = previewBodyBeforeReview,
                        title = stringRes("Choose your Ledger"),
                        devices =
                            listOf(
                                LedgerDeviceItemState.previewButton.copy(name = stringRes("Harry Ledger")),
                                LedgerDeviceItemState.previewButton.copy(name = stringRes("Office Ledger")),
                            ),
                    ),
            )

        val previewIssue =
            previewScanning.copy(
                content =
                    LedgerSignContent.Issue(
                        icon = R.drawable.ic_ledger_alert_circle,
                        isBadge = true,
                        title = stringRes("Zcash App Not Opened"),
                        message =
                            stringRes(
                                "You declined opening the Zcash app on your Ledger. Try again and confirm " +
                                    "“Open Zcash” on your device."
                            ),
                        primary = ButtonState(stringRes("Try again")),
                    ),
            )
    }
}

/**
 * The recipient of the transaction as the user entered it, shown whole while the device shows its own
 * rendering of it, so the two can be compared. [address] is never truncated and never logged.
 *
 * @param hint what to compare, which depends on how much of the address the connected app shows.
 */
data class LedgerSignRecipient(
    val title: StringResource,
    val address: String,
    val hint: StringResource,
) {
    /**
     * Overridden to keep the address out of logs.
     */
    override fun toString() = "LedgerSignRecipient(title=$title, address=***, hint=$hint)"
}

/**
 * What the sheet shows above Cancel Transaction.
 */
sealed interface LedgerSignContent {
    /**
     * A phase drawn under the sheet's header, whose line under the title is [body].
     */
    sealed interface Waiting : LedgerSignContent {
        val body: StringResource
    }

    /**
     * A phase of the session the user only waits through, or acts on at the device; [status] sits
     * next to the spinner. [recipient], when present, is the address the device is showing, for the
     * user to compare. [notice], when present, is a suggestion shown under it; it never blocks the
     * session.
     */
    data class Progress(
        override val body: StringResource,
        val status: StringResource,
        val recipient: LedgerSignRecipient? = null,
        val notice: StringResource? = null,
    ) : Waiting

    /**
     * More than one Ledger is in range, or the last session met the wrong one: [title] heads the
     * [devices], and a tap on one connects to it.
     */
    data class Devices(
        override val body: StringResource,
        val title: StringResource,
        val devices: List<LedgerDeviceItemState>,
    ) : Waiting

    /**
     * A failed session. [primary] is absent where nothing in the app can fix the issue and Cancel
     * Transaction is the only way on.
     */
    data class Issue(
        @get:DrawableRes
        override val icon: Int,
        override val isBadge: Boolean,
        override val title: StringResource,
        override val message: StringResource,
        override val primary: ButtonState?,
    ) : LedgerSignContent,
        LedgerErrorContentState {
        override val secondary: ButtonState? = null
    }
}
