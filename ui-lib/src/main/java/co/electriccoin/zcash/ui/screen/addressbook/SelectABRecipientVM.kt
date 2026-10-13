package co.electriccoin.zcash.ui.screen.addressbook

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZashiAccount
import co.electriccoin.zcash.ui.common.repository.EnhancedABContact
import co.electriccoin.zcash.ui.common.usecase.GetABContactsUseCase
import co.electriccoin.zcash.ui.common.usecase.GetWalletAccountsUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveABContactPickedUseCase
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.listitem.ContactListItemState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByAddress
import co.electriccoin.zcash.ui.screen.contact.AddZashiABContactArgs
import co.electriccoin.zcash.ui.screen.scan.ScanArgs
import co.electriccoin.zcash.ui.screen.scan.ScanFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SelectABRecipientVM(
    getAddressBookContacts: GetABContactsUseCase,
    getWalletAccountsUseCase: GetWalletAccountsUseCase,
    private val observeContactPicked: ObserveABContactPickedUseCase,
    private val navigationRouter: NavigationRouter
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    val state =
        combine(
            getAddressBookContacts.observe(zcashContactsOnly = true),
            getWalletAccountsUseCase.observe()
        ) { contacts, accounts ->
            if (accounts != null && accounts.size > 1) {
                createStateWithAccounts(contacts, accounts)
            } else {
                createStateWithoutAccounts(contacts)
            }
        }.flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
                initialValue = createStateWithoutAccounts(contacts = null)
            )

    @Suppress("SpreadOperator")
    private fun createStateWithAccounts(
        contacts: List<EnhancedABContact>?,
        accounts: List<WalletAccount>
    ): AddressBookState {
        val accountItems =
            listOf(
                AddressBookItem.Title(stringRes(R.string.accounts_addressBook_your)),
                *accounts
                    .filter { !it.isSelected }
                    .map { account ->
                        AddressBookItem.Contact(
                            ContactListItemState(
                                bigIcon =
                                    imageRes(
                                        when (account) {
                                            is KeystoneAccount -> {
                                                co.electriccoin.zcash.ui.design.R.drawable.ic_item_keystone
                                            }

                                            is LedgerAccount -> {
                                                co.electriccoin.zcash.ui.design.R.drawable.ic_item_ledger
                                            }

                                            is ZashiAccount -> {
                                                co.electriccoin.zcash.ui.design.R.drawable.ic_item_zashi
                                            }
                                        }
                                    ),
                                smallIcon = null,
                                isShielded = false,
                                name = account.name,
                                address =
                                    stringResByAddress(
                                        "${account.unifiedAddress.take(ADDRESS_MAX_LENGTH)}..."
                                    ),
                                onClick = { onWalletAccountClick(account) }
                            )
                        )
                    }.toTypedArray()
            )

        val addressBookItems =
            if (contacts.isNullOrEmpty()) {
                listOf(AddressBookItem.Empty)
            } else {
                listOf(
                    AddressBookItem.Title(stringRes(R.string.accounts_addressBook_contacts)),
                    *contacts
                        .map { contact ->
                            AddressBookItem.Contact(
                                ContactListItemState(
                                    bigIcon = getContactInitials(contact),
                                    smallIcon = null,
                                    isShielded = false,
                                    name = stringRes(contact.name),
                                    address = stringResByAddress(contact.address),
                                    onClick = { onContactClick(contact) }
                                )
                            )
                        }.toTypedArray()
                )
            }

        return AddressBookState(
            isLoading = contacts == null,
            items = accountItems + addressBookItems,
            back = predictiveBack,
            manualButton =
                ButtonState(
                    onClick = ::onAddContactManuallyClick,
                    text = stringRes(R.string.addressBook_manualEntry)
                ),
            scanButton =
                ButtonState(
                    onClick = ::onScanContactClick,
                    text = stringRes(R.string.addressBook_scanAddress)
                ),
            title = stringRes(R.string.addressBook_selectRecipient),
            info = null
        )
    }

    private fun createStateWithoutAccounts(contacts: List<EnhancedABContact>?): AddressBookState =
        AddressBookState(
            isLoading = contacts == null,
            items =
                contacts
                    ?.map { contact ->
                        AddressBookItem.Contact(
                            ContactListItemState(
                                bigIcon = getContactInitials(contact),
                                smallIcon = null,
                                isShielded = false,
                                name = stringRes(contact.name),
                                address = stringResByAddress(contact.address),
                                onClick = { onContactClick(contact) },
                            )
                        )
                    }.orEmpty(),
            back = predictiveBack,
            manualButton =
                ButtonState(
                    onClick = ::onAddContactManuallyClick,
                    text = stringRes(R.string.addressBook_manualEntry)
                ),
            scanButton =
                ButtonState(
                    onClick = ::onScanContactClick,
                    text = stringRes(R.string.addressBook_scanAddress)
                ),
            title = stringRes(R.string.addressBook_selectRecipient),
            info = null
        )

    private fun onWalletAccountClick(account: WalletAccount) =
        viewModelScope.launch {
            observeContactPicked.onWalletAccountPicked(account)
            navigationRouter.back()
        }

    private fun getContactInitials(contact: EnhancedABContact): ImageResource =
        imageRes(
            contact.name
                .split(" ")
                .mapNotNull { part ->
                    part.takeIf { it.isNotEmpty() }?.first()?.toString()
                }.take(2)
                .joinToString(separator = "")
        )

    private fun onBack() = navigationRouter.back()

    private fun onContactClick(contact: EnhancedABContact) =
        viewModelScope.launch {
            observeContactPicked.onContactPicked(contact)
            navigationRouter.back()
        }

    private fun onAddContactManuallyClick() = navigationRouter.forward(AddZashiABContactArgs(null))

    private fun onScanContactClick() = navigationRouter.forward(ScanArgs(ScanFlow.ADDRESS_BOOK))
}
