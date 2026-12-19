package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.model.Zatoshi
import org.zecdev.zip321.ZIP321
import org.zecdev.zip321.model.MemoBytes
import org.zecdev.zip321.model.NonNegativeAmount
import org.zecdev.zip321.parser.ParserContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The two-payment ZIP-321 request of a memo note deposit: the value to the vault without a memo, then zero ZEC to
 * the unified address carrying the swap memo, base64url-encoded, and nothing else.
 */
class SwapMemoNoteDepositRequestTest {
    @Test
    fun theRequestPaysTheVaultThenAZeroValuedMemoNote() {
        val uri = request()

        val payments =
            assertIs<ZIP321.ParserResult.Request>(ZIP321.request(uri, ParserContext.MAINNET, null))
                .paymentRequest
                .payments

        assertEquals(2, payments.size)
        val (value, note) = payments
        assertEquals(VAULT, value.recipientAddress.value)
        assertEquals(NonNegativeAmount(AMOUNT.value), value.nonNegativeAmount)
        assertNull(value.memo)
        assertEquals(MAYA_UA, note.recipientAddress.value)
        assertEquals(NonNegativeAmount(0L), note.nonNegativeAmount)
        assertEquals(MemoBytes(MEMO.encodeToByteArray()), note.memo)
        assertTrue(listOf(value, note).all { it.label == null && it.message == null && it.otherParams == null })
    }

    @Test
    fun theRequestEnumeratesBothPaymentsWithAnUnpaddedBase64UrlMemo() {
        val uri = request()

        val encodedMemo = MemoBytes(MEMO.encodeToByteArray()).toBase64URL()
        assertEquals(
            "zcash:?address.1=$VAULT&amount.1=0.002&address.2=$MAYA_UA&amount.2=0&memo.2=$encodedMemo",
            uri
        )
        assertTrue(encodedMemo.none { it == '+' || it == '/' || it == '=' })
    }

    /**
     * The shared vector of iOS's `SwapMemoNoteDepositTests.uriMatchesAndroidVector` (zodl-ios-private #310), with the
     * memo's base64url encoding written out rather than computed, so both platforms build the same bytes.
     */
    @Test
    fun theRequestIsByteIdenticalToTheIosVector() {
        val encodedMemo =
            "PTpFVEguVVNEQzoweDUyOTA4NDAwMDk4NTI3ODg2RTBGNzAzMDA2OTg1N0QyRTQxNjlF" +
                "RTcvdTFyZWZ1bmQ6MjEzODU4MzAwLzMvMDpfL25jOjE1LzA"

        assertEquals(
            "zcash:?address.1=$VAULT&amount.1=0.002&address.2=$MAYA_UA&amount.2=0&memo.2=$encodedMemo",
            request()
        )
    }

    @Test
    fun thePaymentsReadBackFromTheRequestAreTheOnesItWasBuiltWith() {
        assertEquals(
            listOf(
                SwapDepositPayment(address = VAULT, amount = AMOUNT, memo = null),
                SwapDepositPayment(address = MAYA_UA, amount = Zatoshi(0L), memo = MEMO),
            ),
            SwapMemoNoteDepositRequest.payments(request(), ParserContext.MAINNET)
        )
    }

    /**
     * An amount of more than eight significant digits is written and read back to the zatoshi, so the deposit still
     * pays the quote: 1.23456789 ZEC, and a Max-style amount of a whole balance, 12.34567891 ZEC. Rendered through
     * `NonNegativeAmount.toZecValueString` they came out as 1.2345679 and 12.345679 ZEC.
     */
    @Test
    fun anAmountOfMoreThanEightSignificantDigitsStaysExact() {
        listOf(
            Zatoshi(123_456_789L) to "1.23456789",
            Zatoshi(1_234_567_891L) to "12.34567891",
        ).forEach { (amount, rendered) ->
            val uri = request(amount = amount)

            assertTrue(uri.contains("&amount.1=$rendered&"), uri)
            assertEquals(amount, SwapMemoNoteDepositRequest.payments(uri, ParserContext.MAINNET).first().amount)
        }
    }

    /** A memo of the full 512 UTF-8 bytes, multi-byte characters included, survives the round trip. */
    @Test
    fun aFullLengthMultiByteMemoRoundTrips() {
        val memo = "ž".repeat(MAX_MEMO_BYTES / 2)

        val payments = SwapMemoNoteDepositRequest.payments(request(memo = memo), ParserContext.MAINNET)

        assertEquals(memo, payments[1].memo)
    }

    @Test
    fun aDepositWithoutValueIsNeverRequested() {
        assertFailsWith<IllegalArgumentException> { request(amount = Zatoshi(0L)) }
    }

    @Test
    fun aMemoThatIsEmptyOrTooLongIsNeverRequested() {
        assertFailsWith<IllegalArgumentException> { request(memo = "") }
        assertFailsWith<IllegalArgumentException> { request(memo = "ž".repeat(MAX_MEMO_BYTES / 2 + 1)) }
    }

    @Test
    fun theValueIsPaidOnlyToATransparentVault() {
        assertFails { request(vault = MAYA_UA) }
        assertFails { request(vault = "not-an-address") }
    }

    /** The memo note is shielded: a transparent memo note address could carry no memo. */
    @Test
    fun theMemoNoteIsPaidOnlyToAUnifiedAddress() {
        assertFails { request(memoAddress = VAULT) }
        assertFails { request(memoAddress = SAPLING) }
    }

    private fun request(
        vault: String = VAULT,
        amount: Zatoshi = AMOUNT,
        memoAddress: String = MAYA_UA,
        memo: String = MEMO,
    ) = SwapMemoNoteDepositRequest.uri(
        vaultAddress = vault,
        amount = amount,
        memoAddress = memoAddress,
        memo = memo,
        context = ParserContext.MAINNET
    )
}

private const val MAX_MEMO_BYTES = 512

private const val VAULT = "t1bRYLAuvtUspdxYJmYSHtoHVYbzDNHpy6r"

private const val MAYA_UA =
    "u1fcwchlpy2u0t9hdl8wcku8dmvrhwz6lk0jwj2z56ylxhacpn9jnx5sgftx8kv7s97ay37gclcm495panxkz0pyq5479s7vn" +
        "r90a03sdppp4mupw6vmesh7sf2ym99f4gjl9utaw4eyup53vn7hthu7shms0ct79876xtjk7r8qg4p582"

private const val SAPLING =
    "zs1z7rejlpsa98s2rrrfkwmaxu53e4ue0ulcrw0h4x5g8jl04tak0d3mm47vdtahatqrlkngh9sly"

private const val MEMO =
    "=:ETH.USDC:0x52908400098527886E0F7030069857D2E4169EE7/u1refund:213858300/3/0:_/nc:15/0"

private val AMOUNT = Zatoshi(200_000L)
