package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.SdkSynchronizer
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.PcztException
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.CreatedTransaction
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Pczt
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.SubmitRejection
import cash.z.ecc.android.sdk.model.TransactionId
import cash.z.ecc.android.sdk.model.TransactionSizeBound
import cash.z.ecc.android.sdk.model.TransactionSubmitResult
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.ZecSend
import co.electriccoin.lightwallet.client.health.OhttpHealthCenter
import co.electriccoin.lightwallet.client.health.runOhttpOperation
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.extension.runOrFallback
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.LedgerMemoNoteDepositException
import co.electriccoin.zcash.ui.common.model.LedgerZeroValueSendException
import co.electriccoin.zcash.ui.common.model.NetworkDimension
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.TPQRecipientRefusedException
import co.electriccoin.zcash.ui.common.model.VersionInfo
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.isZeroValueSendBlocked
import co.electriccoin.zcash.ui.common.model.requireSpendable
import co.electriccoin.zcash.ui.common.model.tpqRecipientRefusal
import co.electriccoin.zcash.ui.common.model.walletAddressOf
import co.electriccoin.zcash.ui.common.provider.PersistableWalletProvider
import co.electriccoin.zcash.ui.common.provider.SignerCapabilitiesProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.zecdev.zip321.ZIP321
import org.zecdev.zip321.model.NonNegativeAmount
import org.zecdev.zip321.model.Payment
import org.zecdev.zip321.parser.ParserContext
import java.math.BigDecimal
import kotlin.time.Instant

@Suppress("TooManyFunctions")
interface ProposalDataSource {
    @Throws(TransactionProposalNotCreatedException::class, InsufficientFundsException::class)
    suspend fun createProposal(account: WalletAccount, send: ZecSend): RegularTransactionProposal

    @Throws(TransactionProposalNotCreatedException::class, InsufficientFundsException::class)
    suspend fun createZip321Proposal(account: WalletAccount, zip321Uri: String): Zip321TransactionProposal

    @Throws(TransactionProposalNotCreatedException::class, InsufficientFundsException::class)
    suspend fun createExactInputProposal(
        account: WalletAccount,
        send: ZecSend,
        quote: SwapQuote,
    ): ExactInputSwapTransactionProposal

    /**
     * The exact input deposit of [quote] proposed from [zip321Uri], the two-payment request of
     * [SwapMemoNoteDepositRequest]: its value payment becomes the proposal's destination, amount and (empty) memo,
     * its memo note payment the proposal's [ExactInputSwapTransactionProposal.memoNote], both read back from
     * [zip321Uri] itself, so [pays] checks what was actually proposed. A [LedgerAccount] is
     * refused before the SDK is asked, with [LedgerMemoNoteDepositException] as the cause: its device never shows the
     * zero-valued memo note.
     */
    @Throws(TransactionProposalNotCreatedException::class, InsufficientFundsException::class)
    suspend fun createExactInputMemoNoteProposal(
        account: WalletAccount,
        zip321Uri: String,
        quote: SwapQuote,
    ): ExactInputSwapTransactionProposal

    @Throws(TransactionProposalNotCreatedException::class, InsufficientFundsException::class)
    suspend fun createExactOutputProposal(
        account: WalletAccount,
        send: ZecSend,
        quote: SwapQuote,
    ): ExactOutputSwapTransactionProposal

    @Throws(TransactionProposalNotCreatedException::class, InsufficientFundsException::class)
    suspend fun createShieldProposal(account: WalletAccount): ShieldTransactionProposal

    /**
     * Propagates the SDK's [PcztException.MultiStepProposalUnsupportedException] untouched: whether a
     * multi-step rejection means "TEX is unsupported on Keystone" depends on what the proposal was
     * for, which only the caller knows (see
     * [co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository.createPCZTFromProposal]).
     */
    @Throws(
        PcztException.CreatePcztFromProposalException::class,
        PcztException.MultiStepProposalUnsupportedException::class
    )
    suspend fun createPcztFromProposal(
        account: WalletAccount,
        proposal: Proposal,
        sizeBound: TransactionSizeBound
    ): Pczt

    @Throws(PcztException.AddProofsToPcztException::class)
    suspend fun addProofsToPczt(pczt: Pczt): Pczt

    /**
     * Creates the transaction of a signed PCZT and submits it. [beforeSending] runs once the transactions are created
     * and stored and before any of them is sent, with the ids the result will carry in [SubmitResult.txIds]. It is
     * not called when no transaction was created, and gets no ids when the SDK stored them but could not return them.
     * Sending waits for it and continues when it throws, because the SDK's Slipstream engine sends stored transactions
     * by itself anyway.
     * An exception means that, as far as the SDK reports, nothing was stored; only the cancellation of the caller can
     * also be thrown later. A failure after storing ends as a [SubmitResult], pending ([SubmitResult.GrpcFailure])
     * unless the SDK refused or rejected the transactions.
     * The SDK never sends the transactions once [submitDeadline] is near, for the first time or again; `null` sets no
     * deadline. A swap deposit passes its own, [TransactionProposal.submitDeadline].
     */
    suspend fun submitTransaction(
        pcztWithProofs: Pczt,
        pcztWithSignatures: Pczt,
        beforeSending: suspend (txIds: List<String>) -> Unit = {},
        submitDeadline: Instant? = null
    ): SubmitResult

    /**
     * Creates the transactions of [proposal] for [account], signed with keys the SDK derives from [seed], the seed the
     * account was derived from, and submits them. Only a software account has one: a hardware-wallet account goes
     * through a PCZT, and a view-only account cannot sign. [seed] is secret: it is passed on, never logged.
     * [beforeSending], [submitDeadline] and what is thrown are as in the PCZT overload.
     */
    suspend fun submitTransaction(
        proposal: Proposal,
        account: WalletAccount,
        seed: FirstClassByteArray,
        sizeBound: TransactionSizeBound,
        beforeSending: suspend (txIds: List<String>) -> Unit = {},
        submitDeadline: Instant? = null
    ): SubmitResult

    @Throws(PcztException.RedactPcztForSignerException::class)
    suspend fun redactPcztForSigner(pczt: Pczt): Pczt
}

class TransactionProposalNotCreatedException(
    cause: Exception
) : Exception(cause)

class InsufficientFundsException(
    cause: Throwable? = null
) : Exception(cause)

class TexUnsupportedOnKSException : Exception("TEX addresses are unsupported on Keystone")

/**
 * Every proposal it creates is for an account that can spend: a view-only account is refused with
 * [co.electriccoin.zcash.ui.common.model.AccountOperationUnsupportedException] before the SDK is
 * asked, whichever flow got this far.
 */
@Suppress("TooManyFunctions")
class ProposalDataSourceImpl(
    private val synchronizerProvider: SynchronizerProvider,
    private val persistableWalletProvider: PersistableWalletProvider,
    private val signerCapabilitiesProvider: SignerCapabilitiesProvider,
) : ProposalDataSource {
    /**
     * Review shows [send]'s recipient, amount and memo, so a proposal whose payments do not add up to [send]'s
     * amount is refused (MOB-2999), as [createZip321Proposal] refuses one for a payment request. The total counts
     * what leaves the wallet for recipients, so the two steps of a TEX send add up to the amount as well.
     */
    override suspend fun createProposal(account: WalletAccount, send: ZecSend): RegularTransactionProposal =
        withContext(Dispatchers.IO) {
            account.requireSpendable()
            account.requireZeroValueSendAllowed(send.amount)
            getOrThrow { synchronizer ->
                val proposal = synchronizer.proposeSend(account, send)
                if (proposal.totalPaymentAmount() != send.amount) {
                    throw TransactionProposalNotCreatedException(
                        IllegalStateException("The proposal does not pay the amount to review"),
                    )
                }
                RegularTransactionProposal(
                    destination = send.destination,
                    amount = send.amount,
                    memo = send.memo,
                    proposal = proposal,
                )
            }
        }

    /**
     * Refuses any request that is not for exactly one payment, so the proposal never pays a recipient the review
     * screen does not show. The SDK never sees [zip321Uri] itself: it proposes from [canonicalZip321Uri], rebuilt
     * from the one parsed payment, so a request the SDK's own ZIP-321 parser would read differently (an unusual key
     * spelling, a parameter only one of the parsers knows) cannot add a payment. The memo travels as its original
     * bytes, which [Synchronizer.proposeTransfer] (a text memo) could not carry unchanged. A proposal whose payments
     * do not add up to the shown amount is refused as well.
     */
    override suspend fun createZip321Proposal(account: WalletAccount, zip321Uri: String): Zip321TransactionProposal =
        withContext(Dispatchers.IO) {
            account.requireSpendable()
            getOrThrow { synchronizer ->
                val payment = singlePaymentOf(zip321Uri)
                val amount =
                    payment.nonNegativeAmount?.toZatoshi()
                        ?: throw TransactionProposalNotCreatedException(IllegalArgumentException("Null amount"))
                account.requireZeroValueSendAllowed(amount)

                val destination =
                    synchronizer.walletAddressOf(payment.recipientAddress.value) ?: error("Invalid address type")
                synchronizer.requireTPQRecipientAllowed(account, destination)

                val proposal =
                    synchronizer.proposeFulfillingPaymentUri(
                        account = account.sdkAccount,
                        uri = canonicalZip321Uri(payment, amount),
                        sizeBound = sizeBoundOf(account)
                    )

                if (proposal.totalPaymentAmount() != amount) {
                    throw TransactionProposalNotCreatedException(
                        IllegalStateException("The proposal does not pay the requested amount"),
                    )
                }

                Zip321TransactionProposal(
                    destination = destination,
                    amount = amount,
                    memo = Memo(payment.memo?.data?.decodeToString() ?: ""),
                    proposal = proposal,
                )
            }
        }

    /**
     * Refused before the SDK is asked, so no proposal for a send the account cannot sign ever exists.
     */
    private fun WalletAccount.requireZeroValueSendAllowed(amount: Zatoshi) {
        if (isZeroValueSendBlocked(amount)) {
            throw TransactionProposalNotCreatedException(LedgerZeroValueSendException())
        }
    }

    /**
     * Refused before the SDK is asked, as [requireZeroValueSendAllowed] is: a memo note deposit always carries a
     * zero-valued output, which a Ledger signs without showing it.
     *
     * MOB-2996: re-enable SwapKit memo-note deposits (Maya, and Flashnet once enabled) for Ledger accounts once the
     * Zcash app displays zero-valued memo outputs.
     */
    private fun WalletAccount.requireMemoNoteDepositAllowed() {
        if (this is LedgerAccount) {
            throw TransactionProposalNotCreatedException(LedgerMemoNoteDepositException())
        }
    }

    private fun singlePaymentOf(zip321Uri: String): Payment =
        when (
            val request =
                ZIP321.request(
                    uriString = zip321Uri,
                    context =
                        when (VersionInfo.NETWORK_DIMENSION) {
                            NetworkDimension.MAINNET -> ParserContext.MAINNET
                            NetworkDimension.TESTNET -> ParserContext.TESTNET
                        },
                    validatingRecipients = null
                )
        ) {
            is ZIP321.ParserResult.Request -> {
                request.paymentRequest.payments.singleOrNull()
                    ?: throw TransactionProposalNotCreatedException(
                        IllegalArgumentException("ZIP321 URI must request exactly one payment"),
                    )
            }

            else -> {
                throw TransactionProposalNotCreatedException(IllegalArgumentException("Invalid ZIP321 URI"))
            }
        }

    override suspend fun createExactInputProposal(
        account: WalletAccount,
        send: ZecSend,
        quote: SwapQuote,
    ): ExactInputSwapTransactionProposal =
        withContext(Dispatchers.IO) {
            account.requireSpendable()
            account.requireZeroValueSendAllowed(send.amount)
            getOrThrow { synchronizer ->
                ExactInputSwapTransactionProposal(
                    destination = send.destination,
                    amount = send.amount,
                    memo = send.memo,
                    proposal = synchronizer.proposeSend(account, send),
                    quote = quote,
                )
            }
        }

    override suspend fun createExactInputMemoNoteProposal(
        account: WalletAccount,
        zip321Uri: String,
        quote: SwapQuote,
    ): ExactInputSwapTransactionProposal =
        withContext(Dispatchers.IO) {
            account.requireSpendable()
            account.requireMemoNoteDepositAllowed()
            getOrThrow { synchronizer ->
                val payments = SwapMemoNoteDepositRequest.payments(zip321Uri)
                require(payments.size == 2) { "A memo note deposit has two payments, not ${payments.size}" }
                val (value, memoNote) = payments
                require(value.memo == null) { "The value payment of a memo note deposit carries no memo" }
                val destination = synchronizer.walletAddressOf(value.address) ?: error("Invalid address type")
                synchronizer.requireTPQRecipientAllowed(account, destination)
                val proposal =
                    synchronizer.proposeFulfillingPaymentUri(
                        account = account.sdkAccount,
                        uri = zip321Uri,
                        sizeBound = sizeBoundOf(account)
                    )
                if (proposal.totalPaymentAmount() != value.amount + memoNote.amount) {
                    throw TransactionProposalNotCreatedException(
                        IllegalStateException("The proposal does not pay the requested amount"),
                    )
                }
                ExactInputSwapTransactionProposal(
                    destination = destination,
                    amount = value.amount,
                    memo = Memo(""),
                    proposal = proposal,
                    quote = quote,
                    memoNote = memoNote,
                )
            }
        }

    override suspend fun createExactOutputProposal(
        account: WalletAccount,
        send: ZecSend,
        quote: SwapQuote,
    ): ExactOutputSwapTransactionProposal =
        withContext(Dispatchers.IO) {
            account.requireSpendable()
            account.requireZeroValueSendAllowed(send.amount)
            getOrThrow { synchronizer ->
                ExactOutputSwapTransactionProposal(
                    destination = send.destination,
                    amount = send.amount,
                    memo = send.memo,
                    proposal = synchronizer.proposeSend(account, send),
                    quote = quote,
                )
            }
        }

    override suspend fun createShieldProposal(account: WalletAccount): ShieldTransactionProposal =
        withContext(Dispatchers.IO) {
            account.requireSpendable()
            getOrThrow { synchronizer ->
                val newProposal =
                    synchronizer.proposeShielding(
                        account = account.sdkAccount,
                        shieldingThreshold = Zatoshi(DEFAULT_SHIELDING_THRESHOLD),
                        // Using empty string for memo to clear the default memo prefix value defined in the SDK
                        memo = "",
                        // Using null will select whichever of the account's trans. receivers has funds to shield
                        transparentReceiver = null
                    )

                newProposal
                    ?.let { ShieldTransactionProposal(proposal = it) }
                    ?: throw NullPointerException("transparent balance is zero or below `shieldingThreshold`")
            }
        }

    override suspend fun createPcztFromProposal(
        account: WalletAccount,
        proposal: Proposal,
        sizeBound: TransactionSizeBound
    ): Pczt =
        withContext(Dispatchers.IO) {
            account.requireSpendable()
            synchronizerProvider.getSynchronizer().createPcztFromProposal(
                accountUuid = account.sdkAccount.accountUuid,
                proposal = proposal,
                sizeBound = sizeBound
            )
        }

    override suspend fun addProofsToPczt(pczt: Pczt): Pczt =
        withContext(Dispatchers.IO) {
            synchronizerProvider
                .getSynchronizer()
                .addProofsToPczt(pczt)
        }

    override suspend fun submitTransaction(
        pcztWithProofs: Pczt,
        pcztWithSignatures: Pczt,
        beforeSending: suspend (txIds: List<String>) -> Unit,
        submitDeadline: Instant?
    ): SubmitResult =
        submitTransactionInternal(MULTI_SUBMIT_PCZT_TAG, beforeSending) {
            it.broadcaster.createTransactionFromPczt(
                pcztWithProofs = pcztWithProofs,
                pcztWithSignatures = pcztWithSignatures,
                submitDeadline = submitDeadline,
            )
        }

    override suspend fun submitTransaction(
        proposal: Proposal,
        account: WalletAccount,
        seed: FirstClassByteArray,
        sizeBound: TransactionSizeBound,
        beforeSending: suspend (txIds: List<String>) -> Unit,
        submitDeadline: Instant?
    ): SubmitResult =
        submitTransactionInternal(MULTI_SUBMIT_TAG, beforeSending) {
            it.broadcaster.createProposedTransactions(
                proposal = proposal,
                account = account.sdkAccount,
                seed = seed,
                sizeBound = sizeBound,
                submitDeadline = submitDeadline,
            )
        }

    override suspend fun redactPcztForSigner(pczt: Pczt): Pczt =
        withContext(Dispatchers.IO) {
            synchronizerProvider
                .getSynchronizer()
                .redactPcztForSigner(pczt)
        }

    /**
     * One explicit user send: its OHTTP requests are attributed to it, and when it ends the health center is told
     * whether it failed and which call decided that, so the private-connection outage detection can tell a send that
     * failed because the private route is down from one that failed for any other reason.
     */
    private suspend fun submitTransactionInternal(
        logTag: String,
        beforeSending: suspend (txIds: List<String>) -> Unit,
        block: suspend (Synchronizer) -> List<CreatedTransaction>
    ): SubmitResult =
        OhttpHealthCenter.shared.runOhttpOperation(isFailure = { it.isOperationFailure() }) {
            submitTransactionAttributed(logTag, beforeSending, block)
        }

    /**
     * Whatever fails before the transactions are stored is thrown. Once they are stored the SDK may send them by
     * itself, so a later failure never ends as an error, which would invite a second payment.
     */
    private suspend fun submitTransactionAttributed(
        logTag: String,
        beforeSending: suspend (txIds: List<String>) -> Unit,
        block: suspend (Synchronizer) -> List<CreatedTransaction>
    ): SubmitResult =
        withContext(Dispatchers.IO) {
            val synchronizer = synchronizerProvider.getSynchronizer()
            val endpoints = getSubmissionEndpoints()
            val transactions = createTransactionsOrNull(logTag) { block(synchronizer) }

            when {
                transactions == null -> {
                    runBeforeSending(logTag, emptyList(), beforeSending)
                    SubmitResult.GrpcFailure(txIds = emptyList())
                }

                transactions.isEmpty() -> {
                    SubmitResult.Failure(
                        txIds = emptyList(),
                        code = MULTI_SUBMIT_EMPTY_TRANSACTION_CODE,
                        description = MULTI_SUBMIT_EMPTY_TRANSACTION_DESCRIPTION
                    )
                }

                else -> {
                    runBeforeSending(logTag, transactions.map { it.txIdString() }, beforeSending)
                    submitStoredTransactions(
                        synchronizer = synchronizer,
                        transactions = transactions,
                        endpointsBeforeCreation = endpoints,
                        logTag = logTag
                    )
                }
            }
        }

    /** The transactions [create] stored, or null when the SDK stored them but could not return them. */
    private suspend inline fun createTransactionsOrNull(
        logTag: String,
        create: () -> List<CreatedTransaction>
    ): List<CreatedTransaction>? =
        try {
            create()
        } catch (e: TransactionEncoderException.TransactionNotFoundException) {
            currentCoroutineContext().ensureActive()
            Twig.error(e) { "$logTag The SDK could not return what it stored; it stays pending." }
            null
        }

    private suspend fun runBeforeSending(
        logTag: String,
        txIds: List<String>,
        beforeSending: suspend (txIds: List<String>) -> Unit
    ) {
        runOrFallback("$logTag The step before sending failed; sending continues.", fallback = Unit) {
            beforeSending(txIds)
        }
    }

    /**
     * Submits stored [transactions] to the endpoint current now, or to [endpointsBeforeCreation] when it cannot be
     * read. A submission that throws leaves every transaction unanswered, so pending.
     */
    private suspend fun submitStoredTransactions(
        synchronizer: Synchronizer,
        transactions: List<CreatedTransaction>,
        endpointsBeforeCreation: List<LightWalletEndpoint>,
        logTag: String
    ): SubmitResult {
        val endpoints =
            runOrFallback("$logTag Unable to read the current endpoint again.", endpointsBeforeCreation) {
                getSubmissionEndpoints()
            }
        Twig.info {
            "$logTag Created ${transactions.size} transaction(s); submitting to ${endpoints.size} endpoint(s)."
        }

        val submitResults =
            runOrFallback("$logTag Submitting failed; the stored transactions stay pending.", fallback = null) {
                submitCreatedTransactions(
                    synchronizer = synchronizer,
                    transactions = transactions,
                    endpoints = endpoints,
                    logTag = logTag
                )
            } ?: transactions.map { it.toUnansweredResult() }

        Twig.debug { "Internal transaction submit results: $submitResults" }

        /*
         * Whether a transaction failed is the SDK's verdict over every endpoint it was submitted to, not the
         * refusal one endpoint returned: read it once every submission has settled.
         */
        val rejections =
            runOrFallback("$logTag Unable to read the rejected transactions.", fallback = NO_REJECTIONS) {
                synchronizer.rejectedTransactions.first()
            }
        val result = submitResults.toSubmitResult(rejections = rejections)

        if (synchronizer is SdkSynchronizer) {
            runOrFallback("$logTag Unable to refresh the transactions.", fallback = Unit) {
                synchronizer.refreshTransactions()
            }
            runOrFallback("$logTag Unable to refresh the balances.", fallback = Unit) {
                synchronizer.refreshAllBalances()
            }
        }

        Twig.debug { "Transaction submit result: $result" }
        return result
    }

    private suspend fun submitCreatedTransactions(
        synchronizer: Synchronizer,
        transactions: List<CreatedTransaction>,
        endpoints: List<LightWalletEndpoint>,
        logTag: String
    ): List<TransactionSubmitResult> =
        MultiEndpointTransactionSubmitter(
            submit = { transaction, endpoint ->
                synchronizer.broadcaster.submit(transaction, endpoint)
            }
        ).submitTransactions(
            transactions = transactions,
            endpoints = endpoints,
            logTag = logTag
        )

    /**
     * Resolves which endpoint a created transaction is broadcast to. Returns only the current
     * endpoint - the one the wallet is actively using for sync and queries. In automatic mode this
     * is the OHTTP gateway when available (chosen by ServerFallbackPolicy), or a manually-selected
     * fallback when OHTTP is down.
     *
     * In automatic mode, submit ONLY to the current endpoint (OHTTP gateway when
     * available). Never broadcast to multiple servers - that would expose the tx to all operators
     * and defeat OHTTP's IP hiding. The current endpoint already provides the right privacy/Tor
     * routing, as determined by ServerFallbackPolicy.
     */
    internal suspend fun getSubmissionEndpoints(): List<LightWalletEndpoint> {
        val currentEndpoint = persistableWalletProvider.requirePersistableWallet().endpoint
        return listOf(currentEndpoint)
    }

    private suspend fun sizeBoundOf(account: WalletAccount): TransactionSizeBound =
        signerCapabilitiesProvider.forAccount(account).sizeBound

    /** Proposes [send] from [account] within the size bound its signer can handle. */
    private suspend fun Synchronizer.proposeSend(account: WalletAccount, send: ZecSend): Proposal {
        requireTPQRecipientAllowed(account, send.destination)
        return proposeTransfer(
            account = account.sdkAccount,
            recipient = send.destination.address,
            amount = send.amount,
            memo = send.memo.value,
            sizeBound = sizeBoundOf(account)
        )
    }

    /**
     * Refuses a PQ-only [destination] the account cannot pay ([tpqRecipientRefusal]). No [WalletAddress] constructor
     * validates its string, so the SDK is asked whatever the subtype ([Synchronizer.isTPQAddress]).
     */
    private suspend fun Synchronizer.requireTPQRecipientAllowed(account: WalletAccount, destination: WalletAddress) {
        if (destination is WalletAddress.TPQ || isTPQAddress(destination.address)) {
            tpqRecipientRefusal(account)?.let { throw TPQRecipientRefusedException(it) }
        }
    }

    /** A cancelled caller gets its cancellation, not a proposal that could not be created. */
    @Suppress("TooGenericExceptionCaught")
    private suspend inline fun <T : Any> getOrThrow(block: (Synchronizer) -> T): T =
        try {
            val synchronizer = synchronizerProvider.getSynchronizer()
            block(synchronizer)
        } catch (e: TransactionEncoderException.InsufficientFundsException) {
            throw InsufficientFundsException(e)
        } catch (e: TransactionProposalNotCreatedException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            throw TransactionProposalNotCreatedException(e)
        }
}

/**
 * The exact amount, in zatoshi. [NonNegativeAmount.toString] is its only exact accessor:
 * [NonNegativeAmount.toZecValueString] rounds to eight significant digits.
 */
internal fun NonNegativeAmount.toZatoshi(): Zatoshi = Zatoshi(toString().toLong())

/**
 * The amount as a ZIP-321 `amount` value in ZEC, exact to the zatoshi and without trailing zeros. `ZIP321.uriString`
 * renders through [NonNegativeAmount.toZecValueString] instead, which changes any amount of more than eight
 * significant digits.
 */
internal fun Zatoshi.toZip321Amount(): String =
    BigDecimal
        .valueOf(value, ZEC_DECIMALS)
        .stripTrailingZeros()
        .toPlainString()

/**
 * [payment] as a ZIP-321 URI holding nothing but its recipient, the exact [amount] and its memo bytes, as one
 * unindexed payment. The URI is assembled here rather than by `ZIP321.uriString`, which would change any amount of
 * more than eight significant digits ([toZip321Amount]).
 */
private fun canonicalZip321Uri(payment: Payment, amount: Zatoshi): String =
    buildString {
        append("zcash:")
        append(payment.recipientAddress.value)
        append("?amount=")
        append(amount.toZip321Amount())
        payment.memo?.let {
            append("&memo=")
            append(it.toBase64URL())
        }
    }

/**
 * The [SubmitResult] of a proposal's transactions, from what the multi-endpoint submission returned for each and the
 * SDK's verdict ([Synchronizer.rejectedTransactions], given as [rejections], or a [TransactionSubmitResult.Failure]
 * carrying that verdict in its `rejection`). A `Success` from any endpoint is an acceptance; transport failures are
 * inconclusive and stay pending.
 *
 * A transaction failed only when the SDK recorded it as rejected: every endpoint it was submitted to answered, none
 * accepted it and one refused it for good. A refusal for good returned here is one endpoint's answer, so without that
 * verdict the transaction stays pending (the SDK keeps resubmitting it). Orchard to Ironwood migration transactions
 * are never in [rejections].
 *
 * A transaction refused because of its submit deadline is never sent. When only some are, the result is a `Partial`:
 * the others may have reached a server, so it is neither a failure to simply repeat nor pending.
 */
@Suppress("CyclomaticComplexMethod")
internal fun List<TransactionSubmitResult>.toSubmitResult(
    rejections: Map<TransactionId, SubmitRejection>
): SubmitResult {
    if (isEmpty()) {
        return SubmitResult.Failure(
            txIds = emptyList(),
            code = MULTI_SUBMIT_EMPTY_TRANSACTION_CODE,
            description = MULTI_SUBMIT_EMPTY_TRANSACTION_DESCRIPTION
        )
    }

    val successCount = count { it is TransactionSubmitResult.Success }
    val txIds = map { it.txIdString() }
    val failures = filterIsInstance<TransactionSubmitResult.Failure>()
    val hasNotAttempted = any { it is TransactionSubmitResult.NotAttempted }
    val hasTimeoutFailure =
        failures.any { it.grpcError && it.description == MULTI_SUBMIT_TIMEOUT_DESCRIPTION }
    val grpcFailureReason =
        if (hasTimeoutFailure) {
            SubmitResult.GrpcFailure.Reason.TIMEOUT
        } else {
            null
        }
    val grpcFailureDescription =
        if (hasTimeoutFailure) {
            MULTI_SUBMIT_TIMEOUT_DESCRIPTION
        } else {
            null
        }
    // The transactions the SDK rejected, each with the refusal it recorded.
    val rejected =
        failures.mapNotNull { failure ->
            // Failure.rejection is the SDK's stored verdict (set only when every endpoint answered and none
            // accepted); a transport failure or a refusal beside a pending endpoint carries none.
            (rejections[TransactionId.new(failure.txId)] ?: failure.rejection)?.let { rejection ->
                failure to rejection
            }
        }

    val firstNonGrpcFailure = failures.firstOrNull { !it.grpcError }
    val localRefusal = failures.firstOrNull { it.isRefusedBySdk }
    val deadlineRefusalCount = failures.count { it.isSubmitDeadlinePassed }

    return when {
        successCount == txIds.size -> {
            SubmitResult.Success(txIds = txIds)
        }

        hasNotAttempted -> {
            /*
             * Whether an untouched leg is still sent depends on the SDK engine: Slipstream sends it by itself after
             * about a minute, the lightwalletd engine never does. So it is not reported as pending.
             */
            SubmitResult.Partial(txIds = txIds, statuses = map { it.statusDescription() })
        }

        deadlineRefusalCount in 1 until size -> {
            SubmitResult.Partial(txIds = txIds, statuses = map { it.statusDescription() })
        }

        successCount == 0 && localRefusal != null -> {
            SubmitResult.Failure(
                txIds = txIds,
                code = localRefusal.code,
                description = localRefusal.description,
                rejection = if (localRefusal.isExpired) SubmitRejection.EXPIRED else null
            )
        }

        successCount == 0 && rejected.isNotEmpty() -> {
            // No endpoint accepted and the SDK rejected it: it no longer retries it, so it is not pending.
            val (failure, rejection) = rejected.first()
            SubmitResult.Failure(
                txIds = txIds,
                code = failure.code,
                description = failure.description,
                rejection = rejection
            )
        }

        rejected.isNotEmpty() -> {
            // Some transactions of the proposal were accepted and the SDK rejected another: the existing
            // multi-transaction semantics, funds possibly stuck, which only a Partial result conveys.
            Twig.warn { "Transaction submission was rejected for good: ${rejected.first().second}" }
            SubmitResult.Partial(txIds = txIds, statuses = map { it.statusDescription() })
        }

        else -> {
            // Every non-accepted transaction was attempted and the SDK has not rejected it, so its retry plan
            // remains active. This includes one endpoint's refusal for good while another has not answered:
            // reporting a terminal failure would invite a manual retry while background resubmission can still
            // broadcast the same transaction.
            firstNonGrpcFailure?.let { failure ->
                Twig.warn { "Transaction submission remains pending after rejected code: ${failure.code}" }
            }
            SubmitResult.GrpcFailure(
                txIds = txIds,
                description = grpcFailureDescription,
                reason = grpcFailureReason
            )
        }
    }
}

/**
 * Whether the SDK refused to submit it (expired, built for another consensus branch or too close to its submit
 * deadline): nothing was sent and it never will be, so it is not pending and the user has to build a new one.
 */
private val TransactionSubmitResult.Failure.isRefusedBySdk: Boolean
    get() = isExpired || isWrongConsensusBranch || isSubmitDeadlinePassed

/** The transport failure of a transaction whose submission threw: a server may still have it, so it is pending. */
private fun CreatedTransaction.toUnansweredResult() =
    TransactionSubmitResult.Failure(
        txId = txId,
        grpcError = true,
        code = MULTI_SUBMIT_GRPC_FAILURE_CODE,
        description = MULTI_SUBMIT_UNANSWERED_DESCRIPTION
    )

private fun TransactionSubmitResult.statusDescription() =
    when (this) {
        is TransactionSubmitResult.Success -> {
            "success"
        }

        is TransactionSubmitResult.Failure -> {
            if (grpcError) {
                if (description == MULTI_SUBMIT_TIMEOUT_DESCRIPTION) {
                    MULTI_SUBMIT_TIMEOUT_DESCRIPTION
                } else {
                    MULTI_SUBMIT_GRPC_FAILURE_STATUS
                }
            } else if (isSubmitDeadlinePassed) {
                MULTI_SUBMIT_DEADLINE_STATUS
            } else {
                // Code only: the server-provided description must not flow into the partial-failure
                // support email. Matches the iOS Broadcaster integration, which redacts the rejection
                // message to "rejected code: <code>" so a privately configured server cannot leak.
                "$MULTI_SUBMIT_REJECTED_STATUS_PREFIX$code"
            }
        }

        is TransactionSubmitResult.NotAttempted -> {
            "notAttempted"
        }
    }

sealed interface TransactionProposal

/** When the transactions of this proposal must have been sent: the quote's deadline of a swap deposit, else `null`. */
val TransactionProposal.submitDeadline: Instant?
    get() = (this as? SwapTransactionProposal)?.quote?.deadline

/** A proposal built by the SDK for the wallet's regular send pipeline; it carries the SDK [Proposal] to submit. */
sealed interface SdkTransactionProposal : TransactionProposal {
    val proposal: Proposal
}

/**
 * The one-time migration of funds to the post-quantum transparent address. It is an ordinary SDK [Proposal] from
 * [cash.z.ecc.android.sdk.Synchronizer.proposeTPQMigration], submitted through the regular pipeline; this type only
 * tells the review and progress screens to show the migration layout.
 */
data class TPQMigrationTransactionProposal(
    override val proposal: Proposal,
) : SdkTransactionProposal {
    /** What lands on the PQ address: everything drawn minus the fee. */
    val amountReceived: Zatoshi get() = proposal.totalPaymentAmount()

    val fee: Zatoshi get() = proposal.totalFeeRequired()
}

sealed interface SendTransactionProposal : SdkTransactionProposal {
    val destination: WalletAddress
    val amount: Zatoshi
    val memo: Memo
}

sealed interface SwapTransactionProposal : SendTransactionProposal {
    val quote: SwapQuote

    val totalFees: Zatoshi
        get() = quote.getTotalFeesZatoshi(proposal)

    val totalFeesUsd: BigDecimal
        get() = quote.getTotalFeesUsd(proposal)
}

/**
 * Whether this proposal pays [quote]: built for the same provider, to the same deposit address, for the same exact
 * input and with the same deposit memo. A provider with a shared deposit address tells its swaps apart by the memo
 * alone. A proposal of another quote, such as the one the quote screen showed before the user picked a different
 * provider, must never be confirmed under [quote].
 *
 * A quote with a [SwapQuote.depositMemoAddress] is paid only by a two-output deposit: the value to the deposit
 * address without a memo, and a [ExactInputSwapTransactionProposal.memoNote] of zero ZEC to the memo note address
 * carrying exactly the deposit memo. A quote without one is paid only by a single-output deposit carrying the memo.
 */
fun SwapTransactionProposal.pays(quote: SwapQuote): Boolean =
    this.quote.provider == quote.provider &&
        destination.address == quote.depositAddress.address &&
        BigDecimal(amount.value).compareTo(quote.amountIn) == 0 &&
        paysDepositMemo(quote)

private fun SwapTransactionProposal.paysDepositMemo(quote: SwapQuote): Boolean {
    val memoNote = (this as? ExactInputSwapTransactionProposal)?.memoNote
    val memoAddress = quote.depositMemoAddress
    return if (memoAddress == null) {
        memoNote == null && memo.value == quote.depositMemo.orEmpty()
    } else {
        val expectedNote =
            SwapDepositPayment(address = memoAddress.address, amount = Zatoshi(0L), memo = quote.depositMemo)
        memo.value.isEmpty() && !quote.depositMemo.isNullOrEmpty() && memoNote == expectedNote
    }
}

data class ShieldTransactionProposal(
    override val proposal: Proposal,
) : SdkTransactionProposal

data class RegularTransactionProposal(
    override val destination: WalletAddress,
    override val amount: Zatoshi,
    override val memo: Memo,
    override val proposal: Proposal
) : SendTransactionProposal

data class Zip321TransactionProposal(
    override val destination: WalletAddress,
    override val amount: Zatoshi,
    override val memo: Memo,
    override val proposal: Proposal
) : SendTransactionProposal

/**
 * The exact input deposit of [quote].
 *
 * @param memoNote the zero-valued note carrying the deposit memo of a two-output deposit (see
 * [SwapQuote.depositMemoAddress]), whose value is paid to [destination] without a memo; null for a single-output
 * deposit carrying [memo] itself.
 */
data class ExactInputSwapTransactionProposal(
    override val destination: WalletAddress,
    override val amount: Zatoshi,
    override val memo: Memo,
    override val proposal: Proposal,
    override val quote: SwapQuote,
    val memoNote: SwapDepositPayment? = null,
) : SwapTransactionProposal

data class ExactOutputSwapTransactionProposal(
    override val destination: WalletAddress,
    override val amount: Zatoshi,
    override val memo: Memo,
    override val proposal: Proposal,
    override val quote: SwapQuote,
) : SwapTransactionProposal

/**
 * IMMEDIATE-mode migration send-max: an ordinary send proposal (see
 * [cash.z.ecc.android.sdk.OrchardMigrationSdk.proposeImmediateMigration]) sweeping all spendable
 * Orchard funds into this account's own Ironwood receiver. There is no destination/memo to
 * validate, only an already-built [proposal].
 *
 * Both account types adopt it into the same shared submit pipeline every other send uses (see
 * `MigrationReviewVM.onConfirmImmediate`): a Keystone account routes it through the external-signer
 * QR flow, a software-key (Zashi) account through [ZashiProposalRepository.submit]. Either way the
 * generic Transaction Progress screen renders its sending/success states.
 */
data class MigrationSweepTransactionProposal(
    val amount: Zatoshi,
    override val proposal: Proposal,
) : SdkTransactionProposal

private val NO_REJECTIONS = emptyMap<TransactionId, SubmitRejection>()
private const val DEFAULT_SHIELDING_THRESHOLD = 100000L
private const val ZEC_DECIMALS = 8
private const val MULTI_SUBMIT_TAG = "[MultiSubmit]"
private const val MULTI_SUBMIT_PCZT_TAG = "[MultiSubmit/PCZT]"
private const val MULTI_SUBMIT_EMPTY_TRANSACTION_CODE = -1
private const val MULTI_SUBMIT_EMPTY_TRANSACTION_DESCRIPTION = "No transactions created"
private const val MULTI_SUBMIT_GRPC_FAILURE_STATUS = "grpcFailure"
private const val MULTI_SUBMIT_DEADLINE_STATUS = "notSent: submit deadline"
private const val MULTI_SUBMIT_REJECTED_STATUS_PREFIX = "rejected code: "

/**
 * Whether a send's result is a failed operation for the outage detection: anything but a full success. A relay that
 * is down surfaces as a gRPC failure, or as a partial result across several transactions, not as a rejection; the
 * policy still requires the deciding call's evidence to be a transport failure, so a rejection stays harmless.
 */
internal fun SubmitResult.isOperationFailure(): Boolean = this !is SubmitResult.Success
