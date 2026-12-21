package co.electriccoin.zcash.ui.screen.qrcode

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.usecase.CopyToClipboardUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTPQAddressUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.ShareQRUseCase
import co.electriccoin.zcash.ui.common.viewonly.ViewOnlyContent
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.qrcode.ext.fromReceiveAddressType
import co.electriccoin.zcash.ui.screen.receive.ReceiveAddressType
import co.electriccoin.zcash.ui.util.CURRENCY_TICKER
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class QrCodeVM(
    observeSelectedWalletAccount: ObserveSelectedWalletAccountUseCase,
    addressTypeOrdinal: Int,
    private val copyToClipboard: CopyToClipboardUseCase,
    private val navigationRouter: NavigationRouter,
    private val shareQR: ShareQRUseCase,
    private val viewOnlyContent: ViewOnlyContent,
    getTPQAddress: GetTPQAddressUseCase,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val addressType = ReceiveAddressType.fromOrdinal(addressTypeOrdinal)

    internal val state =
        combine(
            observeSelectedWalletAccount.require(),
            if (addressType == ReceiveAddressType.TPQ) getTPQAddress.observe() else flowOf(null),
        ) { account, tpqAddress ->
            val walletAddress = account.fromReceiveAddressType(addressType, tpqAddress)

            if (walletAddress == null) {
                QrCodeState.Loading
            } else {
                QrCodeState.Prepared.create(
                    walletAddress = walletAddress,
                    title = addressTitle(account, walletAddress),
                    onShare = { onShareClick(walletAddress) },
                    onCopy = { onAddressCopyClick(walletAddress.address) },
                    onAddressCopy = ::onAddressCopyClick,
                    back = predictiveBack,
                )
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
            initialValue = QrCodeState.Loading
        )

    private fun onBack() = navigationRouter.back()

    private fun onShareClick(walletAddress: WalletAddress) {
        viewModelScope.launch {
            shareQR(
                qrData = walletAddress.address,
                shareText = stringRes(R.string.qr_code_share_chooser_text, CURRENCY_TICKER),
                sharePickerText = stringRes(R.string.qr_code_share_chooser_title, CURRENCY_TICKER),
                filenamePrefix = "zcash_address_qr_",
                centerIcon =
                    if (walletAddress is WalletAddress.Transparent || walletAddress is WalletAddress.TPQ) {
                        R.drawable.ic_zec_qr_transparent
                    } else {
                        R.drawable.ic_zec_qr_shielded
                    },
            )
        }
    }

    private fun addressTitle(account: WalletAccount, walletAddress: WalletAddress): StringResource =
        when (walletAddress) {
            is WalletAddress.Unified -> {
                when (account) {
                    is KeystoneAccount -> stringRes(R.string.qr_code_wallet_address_shielded_keystone)
                    is LedgerAccount -> stringRes(R.string.accounts_ledger_shieldedAddress)
                    is ViewOnlyAccount -> viewOnlyContent.receiveShieldedTitle
                    is ZodlAccount -> stringRes(R.string.accounts_zashi_shieldedAddress)
                }
            }

            is WalletAddress.Sapling -> {
                when (account) {
                    is KeystoneAccount -> stringRes(R.string.qr_code_wallet_address_sapling_keystone)

                    is LedgerAccount,
                    is ViewOnlyAccount,
                    is ZodlAccount -> stringRes(R.string.receive_saplingAddress)
                }
            }

            is WalletAddress.Transparent -> {
                when (account) {
                    is ViewOnlyAccount -> viewOnlyContent.receiveTransparentTitle

                    is KeystoneAccount,
                    is LedgerAccount,
                    is ZodlAccount -> stringRes(R.string.accounts_zashi_transparentAddress)
                }
            }

            is WalletAddress.TPQ -> {
                stringRes(R.string.pqMigration_receive_title)
            }

            else -> {
                error("Unsupported address type: $walletAddress")
            }
        }

    private fun onAddressCopyClick(address: String) = copyToClipboard(address)
}
