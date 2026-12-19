package co.electriccoin.zcash.ui.screen.receive

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByAddress

data class ReceiveState(
    val items: List<ReceiveAddressState>?,
    val isLoading: Boolean,
    val back: BackNavigation
)

data class ReceiveAddressState(
    val icon: ImageResource,
    val title: StringResource,
    val subtitle: StyledStringResource,
    val isExpanded: Boolean,
    val colorMode: ColorMode,
    val infoIconButton: IconButtonState,
    val onClick: () -> Unit,
    val isShielded: Boolean,
    val onCopyClicked: () -> Unit,
    val onQrClicked: () -> Unit,
    val onRequestClicked: () -> Unit,
) {
    enum class ColorMode {
        ZASHI,

        /**
         * The indigo scheme of a hardware wallet's shielded address, Keystone and Ledger alike.
         */
        HW_WALLET,
        DEFAULT
    }

    companion object {
        /** The card of the PQ transparent [address], in the default colours with the transparent info icon. */
        @Suppress("LongParameterList")
        fun createTPQ(
            icon: ImageResource,
            address: String,
            isExpanded: Boolean,
            onClick: () -> Unit,
            onCopyClicked: () -> Unit,
            onQrClicked: () -> Unit,
            onRequestClicked: () -> Unit,
            onInfoClicked: () -> Unit,
        ) = ReceiveAddressState(
            icon = icon,
            title = stringRes(R.string.pqMigration_receive_title),
            subtitle = stringResByAddress(value = address),
            isExpanded = isExpanded,
            colorMode = ColorMode.DEFAULT,
            infoIconButton = IconButtonState(R.drawable.ic_receive_zcash_info, onClick = onInfoClicked),
            onClick = onClick,
            isShielded = false,
            onCopyClicked = onCopyClicked,
            onQrClicked = onQrClicked,
            onRequestClicked = onRequestClicked,
        )
    }
}
