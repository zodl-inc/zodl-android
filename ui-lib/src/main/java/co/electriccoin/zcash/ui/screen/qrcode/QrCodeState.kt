package co.electriccoin.zcash.ui.screen.qrcode

import androidx.annotation.DrawableRes
import cash.z.ecc.android.sdk.model.WalletAddress
import co.electriccoin.zcash.ui.design.component.QrState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource

sealed class QrCodeState {
    abstract val back: BackNavigation

    data object Loading : QrCodeState() {
        override val back: BackNavigation = BackNavigation.BackHandler {}
    }

    data class Prepared(
        val qrCodeType: QrCodeType,
        val formatterAddress: StyledStringResource,
        val walletAddress: WalletAddress,
        val onAddressCopy: (String) -> Unit,
        val onQrCodeShare: (String) -> Unit,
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
    }
}

enum class QrCodeType {
    ZASHI,
    KEYSTONE,
    LEDGER
}
