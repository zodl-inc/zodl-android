package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.model.NetworkDimension
import co.electriccoin.zcash.ui.common.model.VersionInfo
import org.zecdev.zip321.ZIP321
import org.zecdev.zip321.model.MemoBytes
import org.zecdev.zip321.model.NonNegativeAmount
import org.zecdev.zip321.model.Payment
import org.zecdev.zip321.model.PaymentRequest
import org.zecdev.zip321.model.RecipientAddress
import org.zecdev.zip321.parser.ParserContext

/**
 * The ZIP-321 payment request of a swap deposit whose memo rides on a note of its own
 * ([co.electriccoin.zcash.ui.common.model.SwapQuote.depositMemoAddress]), as SwapKit requires for Maya: one
 * transaction with two payments, built with the ZIP-321 library rather than by hand.
 *
 * 1. the value: the exact input to the provider's transparent vault, without a memo;
 * 2. the memo note: zero ZEC to the provider's unified address, carrying the swap memo (at most
 *    [Memo.MAX_MEMO_LENGTH_BYTES] UTF-8 bytes, base64url-encoded in the request). It never carries value.
 *
 * The SDK proposes the request with `proposeFulfillingPaymentUri`, which accepts a zero-valued payment to a
 * shielded recipient (only a zero-valued transparent output is rejected), for software and hardware accounts alike.
 *
 * Open question with SwapKit/Maya: since NU6.3 librustzcash builds every payment to an Orchard receiver in the
 * Ironwood bundle (the Orchard turnstile of `zcash_client_backend` input selection), so the memo note is an Ironwood
 * output rather than an Orchard one. Whether Maya reads the memo of an Ironwood output is unconfirmed; it is not
 * worked around here.
 */
object SwapMemoNoteDepositRequest {
    /**
     * The request paying [amount] to [vaultAddress] and a zero-valued note carrying [memo] to [memoAddress]. Throws
     * when the amount is not positive, the memo is empty or too long, the vault is not a transparent address or the
     * memo note address not a unified one of [context]'s network.
     */
    fun uri(
        vaultAddress: String,
        amount: Zatoshi,
        memoAddress: String,
        memo: String,
        context: ParserContext = zip321ParserContext(),
    ): String {
        require(amount.value > 0) { "The deposit must pay a positive amount to the vault" }
        require(memo.isNotEmpty() && Memo.isWithinMaxLength(memo)) { "The deposit memo must fit a shielded output" }
        val vault = RecipientAddress(vaultAddress, context)
        require(vault.isTransparent()) { "The deposit vault must be a transparent address" }
        val memoRecipient = RecipientAddress(memoAddress, context)
        require(context.isUnified(memoAddress)) { "The memo note address must be a unified address" }
        val payments =
            listOf(
                payment(recipient = vault, amount = NonNegativeAmount(amount.value), memo = null),
                payment(
                    recipient = memoRecipient,
                    amount = NonNegativeAmount(0L),
                    memo = MemoBytes(memo.encodeToByteArray())
                ),
            )
        return ZIP321.uriString(PaymentRequest(payments), ZIP321.FormattingOptions.EnumerateAllPayments)
    }

    /**
     * The payments of the ZIP-321 request [zip321Uri] in their order, each with its amount and its memo decoded as
     * UTF-8. Throws when it is not a valid payment request or a payment has no amount.
     */
    fun payments(zip321Uri: String, context: ParserContext = zip321ParserContext()): List<SwapDepositPayment> {
        val request =
            ZIP321.request(uriString = zip321Uri, context = context, validatingRecipients = null)
                as? ZIP321.ParserResult.Request
                ?: throw IllegalArgumentException("Not a ZIP-321 payment request")
        return request.paymentRequest.payments.map { payment ->
            val amount = requireNotNull(payment.nonNegativeAmount) { "A deposit payment has no amount" }
            SwapDepositPayment(
                address = payment.recipientAddress.value,
                amount = Zatoshi(NonNegativeAmount.zecToZatoshi(amount.toZecValueString().toBigDecimal())),
                memo = payment.memo?.data?.decodeToString(),
            )
        }
    }

    private fun payment(recipient: RecipientAddress, amount: NonNegativeAmount, memo: MemoBytes?) =
        Payment(
            recipientAddress = recipient,
            nonNegativeAmount = amount,
            memo = memo,
            label = null,
            message = null,
            otherParams = null
        )
}

/**
 * One payment of a swap deposit's ZIP-321 request, as read back from the request the deposit was proposed from.
 *
 * @param memo the payment's memo decoded as UTF-8, or null when it carries none.
 */
data class SwapDepositPayment(
    val address: String,
    val amount: Zatoshi,
    val memo: String?,
)

/** The ZIP-321 parser context of the network this build runs on. */
internal fun zip321ParserContext(): ParserContext =
    when (VersionInfo.NETWORK_DIMENSION) {
        NetworkDimension.MAINNET -> ParserContext.MAINNET
        NetworkDimension.TESTNET -> ParserContext.TESTNET
    }
