package co.electriccoin.zcash.ui.screen.qrcode

import androidx.annotation.DrawableRes
import cash.z.ecc.android.sdk.model.WalletAddress
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.QrState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.Ellipsize
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByAddress
import co.electriccoin.zcash.ui.design.R as DesignR

sealed class QrCodeState {
    abstract val back: BackNavigation

    data object Loading : QrCodeState() {
        override val back: BackNavigation = BackNavigation.BackHandler {}
    }

    data class Prepared(
        val title: StringResource,
        val formatterAddress: StyledStringResource,
        val walletAddress: WalletAddress,
        /** A red line under the address, such as the limited-support warning of the PQ Transparent address. */
        val warning: StringResource? = null,
        /** The privacy badge under the QR: maximum privacy for shielded addresses, low privacy for transparent ones. */
        val badgeText: StringResource,
        /**
         * Drawn in the privacy badge in the badge's text colour in place of the address type's own icon: the outlined
         * alert of the PQ Transparent address. Null keeps the address type's icon.
         */
        val badgeIcon: ImageResource.ByDrawable? = null,
        /** Above [copyButton]. For the PQ Transparent address it is a text button and Copy is the primary one. */
        val shareButton: ButtonState,
        val copyButton: ButtonState,
        val onAddressCopy: (String) -> Unit,
        override val back: BackNavigation,
    ) : QrCodeState() {
        fun toQrState(
            contentDescription: StringResource? = null,
            @DrawableRes centerImageResId: Int? = null
        ) = QrState(
            qrData = walletAddress.address,
            contentDescription = contentDescription,
            centerImage = centerImageResId
        )

        companion object {
            /** For the ViewModel and the previews; the PQ Transparent address gets its warning, badge and buttons. */
            fun create(
                walletAddress: WalletAddress,
                title: StringResource,
                onShare: () -> Unit,
                onCopy: () -> Unit,
                onAddressCopy: (String) -> Unit,
                back: BackNavigation,
            ): Prepared {
                val isTPQ = walletAddress is WalletAddress.TPQ
                return Prepared(
                    title = title,
                    formatterAddress =
                        stringResByAddress(
                            walletAddress.address,
                            if (walletAddress is WalletAddress.Transparent) Ellipsize.NONE else Ellipsize.MIDDLE
                        ),
                    walletAddress = walletAddress,
                    warning = stringRes(R.string.pqMigration_qr_limitedSupport).takeIf { isTPQ },
                    badgeText =
                        stringRes(
                            if (walletAddress is WalletAddress.Unified || walletAddress is WalletAddress.Sapling) {
                                R.string.component_maxPrivacy
                            } else {
                                R.string.component_lowPrivacy
                            }
                        ),
                    badgeIcon = ImageResource.ByDrawable(DesignR.drawable.ic_alert_circle_outline).takeIf { isTPQ },
                    shareButton =
                        ButtonState(
                            text = stringRes(R.string.addressDetails_shareQR),
                            style = if (isTPQ) ButtonStyle.TERTIARY else ButtonStyle.PRIMARY,
                            icon = R.drawable.ic_share,
                            onClick = onShare
                        ),
                    copyButton =
                        ButtonState(
                            text = stringRes(R.string.addressDetails_copyAddress),
                            style = if (isTPQ) ButtonStyle.PRIMARY else ButtonStyle.SECONDARY,
                            icon = R.drawable.ic_qr_copy,
                            onClick = onCopy
                        ),
                    onAddressCopy = onAddressCopy,
                    back = back,
                )
            }
        }
    }
}
