package co.electriccoin.zcash.ui.screen.receive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.NavigationTargets
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry
import co.electriccoin.zcash.ui.common.usecase.CopyToClipboardUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTPQAddressUseCase
import co.electriccoin.zcash.ui.common.usecase.NavigateToRequestZecUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveAccountIconUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.viewonly.ViewOnlyContent
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByAddress
import co.electriccoin.zcash.ui.screen.receive.ReceiveAddressState.ColorMode.DEFAULT
import co.electriccoin.zcash.ui.screen.receive.ReceiveAddressState.ColorMode.HW_WALLET
import co.electriccoin.zcash.ui.screen.receive.ReceiveAddressState.ColorMode.ZASHI
import co.electriccoin.zcash.ui.screen.receive.ReceiveAddressType.Sapling
import co.electriccoin.zcash.ui.screen.receive.ReceiveAddressType.TPQ
import co.electriccoin.zcash.ui.screen.receive.ReceiveAddressType.Transparent
import co.electriccoin.zcash.ui.screen.receive.ReceiveAddressType.Unified
import co.electriccoin.zcash.ui.screen.receive.info.ShieldedAddressInfoArgs
import co.electriccoin.zcash.ui.screen.receive.info.TransparentAddressInfoArgs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

class ReceiveVM(
    observeSelectedWalletAccount: ObserveSelectedWalletAccountUseCase,
    private val copyToClipboard: CopyToClipboardUseCase,
    private val navigationRouter: NavigationRouter,
    private val navigateToRequestZec: NavigateToRequestZecUseCase,
    private val viewOnlyContent: ViewOnlyContent,
    private val observeAccountIcon: ObserveAccountIconUseCase,
    private val tpqMigrationEntry: TPQMigrationEntry,
    getTPQAddress: GetTPQAddressUseCase,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val expandedIndex = MutableStateFlow(0)

    internal val state =
        combine(
            expandedIndex,
            observeSelectedWalletAccount.require(),
            observeAccountIcon.observeAll(),
            getTPQAddress.observe(),
        ) { expandedIndex, account, colors, tpqAddress ->
            val icon =
                if (account is ZodlAccount) {
                    imageRes(R.drawable.ic_zec_round_full)
                } else {
                    observeAccountIcon.iconOf(colors, account)
                }
            ReceiveState(
                items =
                    listOfNotNull(
                        createAddressState(
                            account = account,
                            icon = icon,
                            address = account.unifiedAddress,
                            type = Unified,
                            isExpanded = expandedIndex == 0,
                            onClick = { onAddressClick(0) }
                        ),
                        createAddressState(
                            account = account,
                            icon = icon,
                            address = account.transparentAddress,
                            type = Transparent,
                            isExpanded = expandedIndex == 1,
                            onClick = { onAddressClick(1) }
                        ),
                        tpqAddress.addressOf(account)?.let { address ->
                            ReceiveAddressState.createTPQ(
                                icon = icon,
                                address = address,
                                isExpanded = expandedIndex == 2,
                                onClick = { onAddressClick(2) },
                                onCopyClicked = { copyToClipboard(value = address) },
                                onQrClicked = { onQrCodeClick(TPQ) },
                                onRequestClicked = { onRequestClick(TPQ) },
                                onInfoClicked = { onAddressInfoClick(TPQ) },
                            )
                        },
                    ),
                isLoading = false,
                back = predictiveBack
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
            initialValue =
                ReceiveState(
                    items = null,
                    isLoading = true,
                    back = predictiveBack
                )
        )

    private fun onBack() = navigationRouter.back()

    @Suppress("CyclomaticComplexMethod")
    private fun createAddressState(
        account: WalletAccount,
        icon: ImageResource,
        address: String,
        type: ReceiveAddressType,
        isExpanded: Boolean,
        onClick: () -> Unit,
    ) = ReceiveAddressState(
        icon = icon,
        title = accountTitle(account, type),
        subtitle = stringResByAddress(value = address),
        isShielded = type == Unified,
        onCopyClicked = {
            copyToClipboard(
                value = address
            )
        },
        onQrClicked = { onQrCodeClick(type) },
        onRequestClicked = { onRequestClick(type) },
        onClick = onClick,
        isExpanded = isExpanded,
        colorMode =
            when (account) {
                is KeystoneAccount,
                is LedgerAccount,
                is ViewOnlyAccount -> if (type == Unified) HW_WALLET else DEFAULT

                is ZodlAccount -> if (type == Unified) ZASHI else DEFAULT
            },
        infoIconButton =
            IconButtonState(
                when (type) {
                    Sapling,
                    Unified -> {
                        when (account) {
                            is KeystoneAccount -> R.drawable.ic_receive_ks_shielded_info
                            is LedgerAccount -> R.drawable.ic_receive_ks_shielded_info
                            is ViewOnlyAccount -> R.drawable.ic_receive_ks_shielded_info
                            is ZodlAccount -> R.drawable.ic_receive_zashi_shielded_info
                        }
                    }

                    Transparent,
                    TPQ -> {
                        R.drawable.ic_receive_zcash_info
                    }
                },
                onClick = { onAddressInfoClick(type) }
            )
    )

    private fun accountTitle(
        account: WalletAccount,
        type: ReceiveAddressType
    ): StringResource {
        val isShielded = type == Unified
        return when (account) {
            is KeystoneAccount -> {
                stringRes(
                    if (isShielded) {
                        R.string.accounts_keystone_shieldedAddress
                    } else {
                        R.string.accounts_keystone_transparentAddress
                    }
                )
            }

            is LedgerAccount -> {
                stringRes(
                    if (isShielded) {
                        R.string.accounts_ledger_shieldedAddress
                    } else {
                        R.string.accounts_ledger_transparentAddress
                    }
                )
            }

            is ViewOnlyAccount -> {
                if (isShielded) viewOnlyContent.receiveShieldedTitle else viewOnlyContent.receiveTransparentTitle
            }

            is ZodlAccount -> {
                stringRes(
                    if (isShielded) {
                        R.string.accounts_zashi_shieldedAddress
                    } else {
                        R.string.accounts_zashi_transparentAddress
                    }
                )
            }
        }
    }

    private fun onRequestClick(addressType: ReceiveAddressType) = navigateToRequestZec(addressType.ordinal)

    private fun onQrCodeClick(addressType: ReceiveAddressType) =
        navigationRouter.forward("${NavigationTargets.QR_CODE}/${addressType.ordinal}")

    private fun onAddressClick(index: Int) {
        expandedIndex.update { index }
    }

    private fun onAddressInfoClick(type: ReceiveAddressType) {
        when (type) {
            Sapling,
            Unified -> navigationRouter.forward(ShieldedAddressInfoArgs)

            Transparent -> navigationRouter.forward(TransparentAddressInfoArgs)

            TPQ -> tpqMigrationEntry.navigateToAddressInfo()
        }
    }
}
