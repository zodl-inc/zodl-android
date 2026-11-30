package co.electriccoin.zcash.ui.screen.contact

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SwapBlockchain
import co.electriccoin.zcash.ui.common.provider.BlockchainProvider
import co.electriccoin.zcash.ui.common.usecase.ContactAddressValidationResult
import co.electriccoin.zcash.ui.common.usecase.NavigateToSelectSwapBlockchainUseCase
import co.electriccoin.zcash.ui.common.usecase.SaveABContactUseCase
import co.electriccoin.zcash.ui.common.usecase.ValidateContactNameResult
import co.electriccoin.zcash.ui.common.usecase.ValidateGenericABContactNameUseCase
import co.electriccoin.zcash.ui.common.usecase.ValidateSwapABContactAddressUseCase
import co.electriccoin.zcash.ui.common.usecase.ValidateZashiABContactAddressUseCase
import co.electriccoin.zcash.ui.common.zns.LookUpZnsRecipientUseCase
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.PickerState
import co.electriccoin.zcash.ui.design.component.TextFieldState
import co.electriccoin.zcash.ui.design.util.stringRes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AddGenericABContactVM(
    args: AddGenericABContactArgs,
    blockchainProvider: BlockchainProvider,
    private val validateZashiABContactAddress: ValidateZashiABContactAddressUseCase,
    private val validateSwapABContactAddress: ValidateSwapABContactAddressUseCase,
    private val validateGenericABContactName: ValidateGenericABContactNameUseCase,
    private val saveABContact: SaveABContactUseCase,
    private val navigationRouter: NavigationRouter,
    private val navigateToSelectSwapBlockchain: NavigateToSelectSwapBlockchainUseCase,
    lookUpZnsRecipient: LookUpZnsRecipientUseCase,
) : ViewModel() {
    private val zcashBlockchain = blockchainProvider.getZcashBlockchain()

    private val contactAddress = MutableStateFlow(args.address.orEmpty())
    private val contactName = MutableStateFlow("")
    private val selectedBlockchain = MutableStateFlow<SwapBlockchain?>(null)
    private val isSavingContact = MutableStateFlow(false)

    private val refusedGiftCardLink = RefusedGiftCardLinkAddress()

    private val znsLookup = ContactZnsLookup(lookUpZnsRecipient, contactAddress, viewModelScope)

    /** The typed address, or the address a typed ZNS name resolved to. */
    private val effectiveAddress = znsLookup.effectiveAddress(contactAddress)

    init {
        // A contact saved from a name is labelled with that name, unless the user already typed a label.
        viewModelScope.launch {
            znsLookup.state.collect { zns ->
                if (zns is ContactZnsState.Resolved && contactName.value.isEmpty()) {
                    contactName.update { zns.name.displayName }
                }
            }
        }
    }

    private val addressZashiValidation =
        effectiveAddress
            .map {
                if (it.isEmpty()) null else validateZashiABContactAddress(it)
            }.onEach {
                if (it == ContactAddressValidationResult.Valid || it == ContactAddressValidationResult.NotUnique) {
                    selectedBlockchain.update { zcashBlockchain }
                } else if (selectedBlockchain.value == zcashBlockchain) {
                    selectedBlockchain.update { null }
                }
            }

    private val addressSwapValidation =
        combine(effectiveAddress, selectedBlockchain) { address, blockchain ->
            if (address.isEmpty()) null else validateSwapABContactAddress(address, blockchain)
        }

    private val addressValidation =
        combine(
            addressZashiValidation,
            addressSwapValidation,
            selectedBlockchain,
            znsLookup.state
        ) {
            zashiValidation,
            swapValidation,
            blockchain,
            zns
            ->
            if (zns is ContactZnsState.Failed) return@combine zns.message
            if (zns is ContactZnsState.LookingUp) return@combine null
            val validation =
                when {
                    swapValidation == ContactAddressValidationResult.GiftCardLink -> swapValidation
                    blockchain == null -> null
                    blockchain == zcashBlockchain -> zashiValidation
                    else -> swapValidation
                }

            when (validation) {
                ContactAddressValidationResult.Invalid -> {
                    stringRes(R.string.send_error_invalidAddress)
                }

                ContactAddressValidationResult.NotUnique -> {
                    if (blockchain == null || blockchain == zcashBlockchain) {
                        stringRes(R.string.contact_address_error_not_unique)
                    } else {
                        stringRes(R.string.contact_chain_address_error_not_unique)
                    }
                }

                ContactAddressValidationResult.GiftCardLink -> {
                    stringRes(R.string.contact_error_giftCardLink)
                }

                ContactAddressValidationResult.Valid -> {
                    null
                }

                null -> {
                    null
                }
            }
        }

    private val blockChainPickerState =
        selectedBlockchain
            .map {
                PickerState(
                    bigIcon = it?.chainIcon,
                    smallIcon = null,
                    text = it?.chainName,
                    placeholder = stringRes(co.electriccoin.zcash.ui.design.R.string.general_select),
                    isEnabled = it != zcashBlockchain,
                    onClick = ::onBlockchainClick
                )
            }

    private val addressState =
        refusedGiftCardLink.withAddressError(contactAddress, addressValidation) { address, contactAddressError ->
            TextFieldState(
                value = stringRes(address),
                error = contactAddressError,
                onValueChange = ::onAddressChange
            )
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val nameError =
        contactName
            .mapLatest { name ->
                if (name.isEmpty()) {
                    null
                } else {
                    when (validateGenericABContactName(name)) {
                        ValidateContactNameResult.TooLong -> {
                            stringRes(R.string.addressBook_error_nameLength)
                        }

                        ValidateContactNameResult.NotUnique -> {
                            stringRes(R.string.addressBook_error_nameExists)
                        }

                        ValidateContactNameResult.Valid -> {
                            null
                        }
                    }
                }
            }

    private val nameState =
        combine(contactName, nameError) { name, contactNameError ->
            TextFieldState(
                value = stringRes(name),
                error = contactNameError,
                onValueChange = { newValue ->
                    contactName.update { newValue }
                }
            )
        }

    private val saveButtonState =
        combine(
            addressState,
            nameState,
            isSavingContact,
            znsLookup.state,
        ) { address, name, isSavingContact, zns ->
            ButtonState(
                text = stringRes(R.string.general_save),
                isEnabled =
                    address.error == null &&
                        zns !is ContactZnsState.LookingUp &&
                        name.error == null &&
                        contactAddress.value.isNotEmpty() &&
                        contactName.value.isNotEmpty(),
                onClick = ::onSaveButtonClick,
                isLoading = isSavingContact,
                hapticFeedbackType = HapticFeedbackType.Confirm
            )
        }

    val state =
        combine(
            addressState,
            nameState,
            saveButtonState,
            blockChainPickerState,
            znsLookup.state,
        ) { address, name, saveButton, picker, zns ->
            ABContactState(
                info = null,
                title = stringRes(R.string.addressBook_addNewContact),
                walletAddress = address,
                walletAddressStatus = zns.fieldStatus,
                contactName = name,
                chain = picker,
                negativeButton = null,
                positiveButton = saveButton,
                onBack = ::onBack
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
            initialValue = null
        )

    private fun onBlockchainClick() =
        viewModelScope.launch {
            val result = navigateToSelectSwapBlockchain()
            if (result != null) {
                selectedBlockchain.update { result }
            }
        }

    private fun onBack() = navigationRouter.back()

    private fun onAddressChange(newValue: String) {
        znsLookup.onAddressEdited()
        contactAddress.update { newValue.trim() }
    }

    private fun onSaveButtonClick() =
        viewModelScope.launch {
            if (isSavingContact.value) return@launch
            // A contact saved from a name stores the address the name resolved to, and nothing until it resolved.
            val addressToSave = znsLookup.addressToSave() ?: return@launch
            isSavingContact.update { true }
            val address = contactAddress.value
            val result =
                saveABContact(
                    name = contactName.value,
                    address = addressToSave,
                    chain = selectedBlockchain.value?.takeIf { it != zcashBlockchain }?.chainTicker
                )
            refusedGiftCardLink.onSaveResult(address, result)
            isSavingContact.update { false }
        }
}
