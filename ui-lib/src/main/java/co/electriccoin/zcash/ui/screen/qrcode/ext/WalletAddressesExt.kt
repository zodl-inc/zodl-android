package co.electriccoin.zcash.ui.screen.qrcode.ext

import cash.z.ecc.android.sdk.model.WalletAddress
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.usecase.AccountTPQAddress
import co.electriccoin.zcash.ui.screen.receive.ReceiveAddressType

/** [tpqAddress] is used only for [ReceiveAddressType.TPQ], and only when it belongs to this account. */
internal suspend fun WalletAccount.fromReceiveAddressType(
    receiveAddressType: ReceiveAddressType,
    tpqAddress: AccountTPQAddress?
): WalletAddress? =
    when (receiveAddressType) {
        ReceiveAddressType.Unified -> WalletAddress.Unified.new(unifiedAddress)
        ReceiveAddressType.Sapling -> saplingAddress?.let { WalletAddress.Sapling.new(it) }
        ReceiveAddressType.Transparent -> WalletAddress.Transparent.new(transparentAddress)
        ReceiveAddressType.TPQ -> tpqAddress?.addressOf(this)?.let { WalletAddress.TPQ.new(it) }
    }
