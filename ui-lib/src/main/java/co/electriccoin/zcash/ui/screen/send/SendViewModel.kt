package co.electriccoin.zcash.ui.screen.send

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.ZecSend
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.Spendability
import co.electriccoin.zcash.ui.common.model.isProposalTooLarge
import co.electriccoin.zcash.ui.common.model.maxChipState
import co.electriccoin.zcash.ui.common.model.recipientRefusalMessage
import co.electriccoin.zcash.ui.common.model.spendability
import co.electriccoin.zcash.ui.common.provider.SignerCapabilitiesProvider
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.usecase.CreateProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.GetMaxSendAmountUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.GetWalletAccountsUseCase
import co.electriccoin.zcash.ui.common.usecase.MaxSendTarget
import co.electriccoin.zcash.ui.common.usecase.NavigateToSelectRecipientUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveABContactPickedUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveContactByAddressUseCase
import co.electriccoin.zcash.ui.common.viewmodel.MaxAmountRequester
import co.electriccoin.zcash.ui.common.viewmodel.MaxFeedbackController
import co.electriccoin.zcash.ui.design.component.MaxFeedback
import co.electriccoin.zcash.ui.design.component.MaxTooManyNotesSheetState
import co.electriccoin.zcash.ui.design.component.MaxVariant
import co.electriccoin.zcash.ui.design.component.SendMaxChipState
import co.electriccoin.zcash.ui.screen.contact.AddZashiABContactArgs
import co.electriccoin.zcash.ui.screen.send.model.AmountField
import co.electriccoin.zcash.ui.screen.send.model.AmountState
import co.electriccoin.zcash.ui.screen.send.model.RecipientAddressState
import co.electriccoin.zcash.ui.screen.send.model.ResolvedMaxAmount
import co.electriccoin.zcash.ui.screen.send.model.SendAddressBookState
import co.electriccoin.zcash.ui.screen.send.model.SendStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

@Suppress("TooManyFunctions")
class SendViewModel(
    args: Send,
    exchangeRateRepository: ExchangeRateRepository,
    private val observeContactByAddress: ObserveContactByAddressUseCase,
    private val observeContactPicked: ObserveABContactPickedUseCase,
    private val createProposal: CreateProposalUseCase,
    private val observeWalletAccounts: GetWalletAccountsUseCase,
    private val getSelectedWalletAccount: GetSelectedWalletAccountUseCase,
    private val getMaxSendAmount: GetMaxSendAmountUseCase,
    private val navigateToSelectRecipient: NavigateToSelectRecipientUseCase,
    private val navigationRouter: NavigationRouter,
    private val signerCapabilitiesProvider: SignerCapabilitiesProvider,
) : ViewModel() {
    val recipientAddressState =
        MutableStateFlow(
            RecipientAddressState.new(
                address = args.recipientAddress.orEmpty(),
                type = args.recipientAddressType?.toSdkAddressType(),
                isTPQ = args.recipientAddressType == cash.z.ecc.sdk.model.AddressType.TPQ
            )
        )

    private var onCreateZecSendClickJob: Job? = null

    private val mutableIsCreatingProposal = MutableStateFlow(false)

    /**
     * Whether Review is building the proposal (MOB-2999). The form shows progress on Review and keeps its recipient,
     * amount, memo and currency switch read-only meanwhile, so what is reviewed is what the form showed at the tap.
     * A change that still reaches the form another way (a picked contact, a scan, the account switching) cancels the
     * proposal instead: see [cancelProposalCreation].
     */
    val isCreatingProposal: StateFlow<Boolean> = mutableIsCreatingProposal

    /** The memo text typed in the form; the Max proposal is priced with it. */
    private val memoText = MutableStateFlow("")

    /** This form's send flow: only this form's clearing ends it, not a late clearing of an earlier form. */
    private val flowToken = signerCapabilitiesProvider.beginFlow()

    /**
     * A channel rather than a plain shared flow: a result that arrives while the screen's collector is being
     * recreated (recomposition, configuration change) waits for the next collector instead of being dropped, and is
     * delivered exactly once, so it can never be replayed over a later edit.
     */
    private val maxAmountResolvedEvents = Channel<ResolvedMaxAmount>(Channel.BUFFERED)
    private val amountClearEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The form's amount lives in the screen, so the sheet's OK asks it to clear the field. */
    private val maxFeedback =
        MaxFeedbackController(
            variant = MaxVariant.SEND,
            onClearAmount = ::endMaxAndClearAmount
        )

    private val maxAmountRequester =
        MaxAmountRequester(
            scope = viewModelScope,
            getMaxSendAmount = getMaxSendAmount,
            onFailed = maxFeedback::onFailed,
            endsIntentOnFailure = false
        )

    /** The max amount for the recipient it was computed for. */
    val maxAmountResolved: Flow<ResolvedMaxAmount> = maxAmountResolvedEvents.receiveAsFlow()

    /** Emitted by the too-many-notes sheet's OK: the screen clears the amount. */
    val amountClears: SharedFlow<Unit> = amountClearEvents

    /** Emitted after [amountClears]: the screen focuses the amount field once the sheet is hidden. */
    val amountFocusRequests: SharedFlow<Unit> = maxFeedback.focusRequests

    /**
     * The one-line status above the Review button: the Max failure, which wins and is cleared by a Max retap, an amount
     * edit or an address change, or the fee hint while a Max fill is active. A manual amount edit ends the hint.
     */
    val maxFeedbackState: StateFlow<MaxFeedback?> =
        combine(maxAmountRequester.activeBaseline, maxFeedback.error) { baseline, error ->
            MaxFeedback.of(hint = MaxFeedback.SendHint.takeIf { baseline != null }, error = error)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The blocking too-many-notes sheet while it is shown, null otherwise. */
    val tooManyNotesSheet: StateFlow<MaxTooManyNotesSheetState?> = maxFeedback.sheet

    private val onMaxClickAction: () -> Unit = ::onMaxClick

    /**
     * OK on the proposal-time too-many-notes sheet ([SendStage.TooManyNotes]): end Max, clear the amount and focus its
     * field, the same way the Max sheet's OK does. Ending Max means a later recipient change does not fill the amount
     * in again.
     */
    fun onTooManyNotesOk() {
        endMaxAndClearAmount()
        maxFeedback.requestAmountFocus()
    }

    /**
     * OK on a too-many-notes sheet ends the Max intent the way a manual edit does (see [onAmountEdited]: a Max still
     * being worked out is dropped, the fee hint and any earlier Max note go) and clears the amount.
     */
    private fun endMaxAndClearAmount() {
        onAmountEdited()
        amountClearEvents.tryEmit(Unit)
    }

    /**
     * Started eagerly, unlike the other flows here, because [onMaxClick] reads its current value as the guard for a
     * tap: it must reflect the selected account even before (or between) the view collecting it. This is cheap, as
     * the selected account is already shared eagerly upstream.
     */
    val maxChipState: StateFlow<SendMaxChipState> =
        combine(
            recipientAddressState,
            getSelectedWalletAccount.observe(),
            maxAmountRequester.isInFlight,
            mutableIsCreatingProposal
        ) { recipient, account, isRequesting, isCreatingProposal ->
            maxChipState(
                spendability = account?.spendability ?: Spendability.Determining,
                // Max also works before a recipient is entered (a preview, see MaxSendTarget.NoRecipientYet); it is
                // only off while a typed address is not valid, and while Review builds the proposal.
                isExtraEnabled =
                    !isCreatingProposal && (recipient.address.isEmpty() || recipient.type?.isNotValid == false),
                onClick = onMaxClickAction,
                isRequesting = isRequesting
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            SendMaxChipState(isEnabled = false, onClick = onMaxClickAction)
        )

    @OptIn(ExperimentalCoroutinesApi::class)
    val sendAddressBookState =
        recipientAddressState
            .flatMapLatest { recipientAddressState ->
                combine(
                    observeWalletAccounts.require(),
                    observeContactByAddress(recipientAddressState.address)
                ) { accounts, contact -> accounts to contact }
                    .flatMapLatest { (accounts, contact) ->
                        flow {
                            val exists =
                                contact != null ||
                                    accounts.any { it.unifiedAddress == recipientAddressState.address }
                            val isValid = recipientAddressState.type?.isNotValid == false
                            val mode =
                                if (isValid) {
                                    if (exists) {
                                        SendAddressBookState.Mode.PICK_FROM_ADDRESS_BOOK
                                    } else {
                                        SendAddressBookState.Mode.ADD_TO_ADDRESS_BOOK
                                    }
                                } else {
                                    SendAddressBookState.Mode.PICK_FROM_ADDRESS_BOOK
                                }
                            val isHintVisible = !exists && isValid

                            emit(
                                SendAddressBookState(
                                    mode = mode,
                                    isHintVisible = isHintVisible,
                                    onButtonClick = { onAddressBookButtonClicked(mode, recipientAddressState) }
                                )
                            )

                            if (isHintVisible) {
                                delay(3.seconds)
                                emit(
                                    SendAddressBookState(
                                        mode = mode,
                                        isHintVisible = false,
                                        onButtonClick = { onAddressBookButtonClicked(mode, recipientAddressState) }
                                    )
                                )
                            }
                        }
                    }
            }.stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
                SendAddressBookState(
                    mode = SendAddressBookState.Mode.PICK_FROM_ADDRESS_BOOK,
                    isHintVisible = false,
                    onButtonClick = {
                        onAddressBookButtonClicked(
                            mode = SendAddressBookState.Mode.PICK_FROM_ADDRESS_BOOK,
                            recipient = recipientAddressState.value
                        )
                    }
                )
            )

    init {
        viewModelScope.launch {
            observeContactPicked().collect {
                onRecipientAddressChanged(it)
            }
        }
        viewModelScope.launch {
            // A proposal built for one account must not be reviewed for another
            getSelectedWalletAccount
                .observe()
                .map { it?.sdkAccount?.accountUuid }
                .distinctUntilChanged()
                .drop(1)
                .collect { cancelProposalCreation() }
        }
        exchangeRateRepository.refreshExchangeRateUsd()
    }

    private fun onAddressBookButtonClicked(mode: SendAddressBookState.Mode, recipient: RecipientAddressState) {
        when (mode) {
            SendAddressBookState.Mode.PICK_FROM_ADDRESS_BOOK -> {
                viewModelScope.launch { navigateToSelectRecipient() }
            }

            SendAddressBookState.Mode.ADD_TO_ADDRESS_BOOK -> {
                navigationRouter.forward(AddZashiABContactArgs(recipient.address))
            }
        }
    }

    /**
     * A recipient change cancels a Max still being worked out, and that Max does not start again by itself. Only an
     * amount Max has already filled is priced again for the new recipient.
     *
     * @param repriceMax whether a Max amount filled earlier is priced again for the new recipient. The screen passes
     * false when it writes the address and the amount itself (a payment request, a cleared form): the Max intent
     * then ends and the amount that is written next is not replaced.
     */
    fun onRecipientAddressChanged(state: RecipientAddressState, repriceMax: Boolean = true) {
        val changed = recipientAddressState.value != state
        val hadMaxFill = maxAmountRequester.activeBaseline.value != null
        if (changed) cancelProposalCreation()
        if (changed || !repriceMax) {
            maxAmountRequester.cancel()
            dropUnappliedMaxAmounts()
            maxFeedback.clearError()
        }
        if (!repriceMax) maxAmountRequester.clearIntent()
        recipientAddressState.update { state }
        if (changed && hadMaxFill && repriceMax) {
            // The filled amount was priced for the previous recipient (the fee differs by recipient type, e.g. a TEX
            // recipient needs two steps), so it is requested again for the new one. A Max still being worked out was
            // cancelled above and is not started again. While a typed address is not valid yet the amount stays as it
            // is: Review is off for it anyway.
            requestMax(isReprice = true)
        }
    }

    fun onMemoChanged(text: String) {
        if (memoText.value != text) cancelProposalCreation()
        memoText.update { text }
    }

    /** The user edited the amount field. */
    fun onAmountEdited() {
        cancelProposalCreation()
        maxFeedback.clearError()
        // A request still in flight, or a result not applied yet, must not overwrite what the user just typed
        maxAmountRequester.cancel()
        dropUnappliedMaxAmounts()
        maxAmountRequester.clearIntent()
    }

    /** Drops a Max result that was resolved but not yet applied by the screen. */
    private fun dropUnappliedMaxAmounts() {
        while (maxAmountResolvedEvents.tryReceive().isSuccess) {
            // drain
        }
    }

    fun onMaxClick() {
        if (!maxChipState.value.isEnabled) return
        requestMax(isReprice = false)
    }

    /**
     * Requests the max amount for the recipient as it is now: the entered address, or, while the field is empty, the
     * preview for no recipient yet ([MaxSendTarget.NoRecipientYet]). Does nothing while a typed address is not valid.
     * A request already in flight is left alone ([MaxAmountRequester] ignores the second one).
     */
    private fun requestMax(isReprice: Boolean) {
        val recipient = recipientAddressState.value
        val type = recipient.type
        val target =
            when {
                type != null && type.isNotValid == false -> {
                    MaxSendTarget.Recipient(recipient.address, type, memoText.value, recipient.isTPQ)
                }

                recipient.address.isEmpty() -> {
                    MaxSendTarget.NoRecipientYet
                }

                else -> {
                    return
                }
            }
        if (maxAmountRequester.isInFlight.value) return
        maxFeedback.clearError()
        maxAmountRequester.request(
            target = target,
            onFailure = {
                if (isReprice) {
                    // The amount on the form was priced for the previous recipient and no longer holds: clear it, so
                    // Review cannot go ahead with it.
                    maxAmountRequester.clearIntent()
                    amountClearEvents.tryEmit(Unit)
                }
            }
        ) { max ->
            // The recipient can change while the request runs; the max is only valid for the one it was computed for.
            if (recipientAddressState.value.address == recipient.address) {
                maxAmountResolvedEvents.send(ResolvedMaxAmount(recipient.address, max.amount))
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    fun onCreateZecSendClick(
        newZecSend: ZecSend,
        amountState: AmountState,
        setSendStage: (SendStage) -> Unit
    ) {
        maxAmountRequester.cancel()
        dropUnappliedMaxAmounts()
        if (onCreateZecSendClickJob?.isActive == true) return
        mutableIsCreatingProposal.value = true
        // Started only once it is the current job, so its own end can tell whether it is still the current one
        val job =
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                try {
                    createProposal(newZecSend, amountState.lastFieldChangedByUser == AmountField.FIAT)
                } catch (e: CancellationException) {
                    // The form or the account changed: the proposal is dropped, and that is not a failure to show
                    throw e
                } catch (e: Exception) {
                    setSendStage(
                        if (e.isProposalTooLarge()) {
                            SendStage.TooManyNotes
                        } else {
                            SendStage.SendFailure(
                                error = e.cause?.message ?: e.message ?: "",
                                reason =
                                    e.recipientRefusalMessage(
                                        isTPQRecipient = newZecSend.destination is WalletAddress.TPQ
                                    )
                            )
                        }
                    )
                    Twig.error(e) { "Error creating proposal" }
                } finally {
                    if (onCreateZecSendClickJob === coroutineContext[Job]) {
                        onCreateZecSendClickJob = null
                        mutableIsCreatingProposal.value = false
                    }
                }
            }
        onCreateZecSendClickJob = job
        job.start()
    }

    /**
     * Drops a proposal still being built for Review (MOB-2999): the form or the account it was built from changed, so
     * it no longer matches what the user sees. [CreateProposalUseCase] clears the proposal it stored, and its review is
     * never opened.
     */
    private fun cancelProposalCreation() {
        onCreateZecSendClickJob?.cancel()
        onCreateZecSendClickJob = null
        mutableIsCreatingProposal.value = false
    }

    /**
     * The send form is gone (sent, cancelled or navigated away): the signer capabilities measured for this flow must
     * not be reused by the next send. Review keeps this view model alive, so it does not end the flow early.
     */
    override fun onCleared() {
        signerCapabilitiesProvider.endFlow(flowToken)
        super.onCleared()
    }
}
