package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A quote with a memo note address is paid only by the two-output deposit of exactly its terms: the exact input to
 * the vault without a memo and a zero-valued note carrying exactly its memo to its memo note address. A quote without
 * one, such as a NEAR quote, is paid only by a single-output deposit, as before.
 */
class SwapTransactionProposalPaysTest {
    private val mayaQuote = mayaQuote(MEMO)

    private fun mayaQuote(memo: String) =
        FakeSwapQuote(
            originAsset = SwapAssetTestFixture.zecAsset(),
            destinationAsset = SwapAssetTestFixture.asset(),
            mode = SwapMode.EXACT_INPUT,
            amountIn = BigDecimal(AMOUNT),
            amountInFormatted = BigDecimal("0.002"),
            amountOutFormatted = BigDecimal.ONE,
            depositAddress = VAULT,
            destinationAddress = "destination",
            refundAddress = "refund",
            provider = SwapProvider.MAYA,
            depositMemo = memo,
            depositMemoAddress = MAYA_UA,
        )

    private val nearQuote =
        FakeSwapQuote(
            originAsset = SwapAssetTestFixture.zecAsset(),
            destinationAsset = SwapAssetTestFixture.asset(),
            mode = SwapMode.EXACT_INPUT,
            amountIn = BigDecimal(AMOUNT),
            amountInFormatted = BigDecimal("0.002"),
            amountOutFormatted = BigDecimal.ONE,
            depositAddress = "t1neardeposit",
            destinationAddress = "destination",
            refundAddress = "refund",
            provider = SwapProvider.NEAR,
        )

    @Test
    fun theExactTwoOutputDepositPaysTheQuote() =
        runBlocking {
            assertTrue(memoNoteProposal().pays(mayaQuote))
        }

    @Test
    fun aDepositOfAnotherAmountDoesNotPayTheQuote() =
        runBlocking {
            assertFalse(memoNoteProposal(amount = Zatoshi(AMOUNT - 1)).pays(mayaQuote))
            assertFalse(memoNoteProposal(amount = Zatoshi(AMOUNT + 1)).pays(mayaQuote))
        }

    @Test
    fun aDepositToAnotherVaultDoesNotPayTheQuote() =
        runBlocking {
            assertFalse(memoNoteProposal(vault = "t1othervault").pays(mayaQuote))
        }

    @Test
    fun aMemoNoteWithAnotherMemoDoesNotPayTheQuote() =
        runBlocking {
            assertFalse(memoNoteProposal(note = note(memo = "$MEMO-x")).pays(mayaQuote))
            assertFalse(memoNoteProposal(note = note(memo = null)).pays(mayaQuote))
        }

    /**
     * The memo note's memo is compared byte for byte with the quote's: another case, surrounding whitespace or a
     * canonically equivalent character is another memo, which Maya would read as another instruction.
     */
    @Test
    fun aMemoNoteMemoDifferingInAnyByteDoesNotPayTheQuote() =
        runBlocking {
            listOf(MEMO.lowercase(), " $MEMO", "$MEMO ", "$MEMO\n", MEMO.replace("ETH", "ETH\u200B"))
                .forEach { variant ->
                    assertFalse(memoNoteProposal(note = note(memo = variant)).pays(mayaQuote), variant)
                }
            val kelvinQuote = mayaQuote(MEMO.replace("u1refund", "u1K"))
            assertFalse(
                memoNoteProposal(note = note(memo = MEMO.replace("u1refund", "u1\u212A"))).pays(kelvinQuote)
            )
        }

    /** The memo note address is compared byte for byte too: another case or surrounding whitespace is another one. */
    @Test
    fun aMemoNoteAddressDifferingInAnyByteDoesNotPayTheQuote() =
        runBlocking {
            listOf(MAYA_UA.uppercase(), " $MAYA_UA", "$MAYA_UA ").forEach { variant ->
                assertFalse(memoNoteProposal(note = note(address = variant)).pays(mayaQuote), variant)
            }
        }

    /** The value goes to the vault alone: a memo note carrying any value is not the deposit of the quote. */
    @Test
    fun aMemoNoteCarryingValueDoesNotPayTheQuote() =
        runBlocking {
            assertFalse(memoNoteProposal(note = note(amount = Zatoshi(1L))).pays(mayaQuote))
            assertFalse(memoNoteProposal(note = note(amount = Zatoshi(AMOUNT))).pays(mayaQuote))
        }

    @Test
    fun aMemoNoteToAnotherAddressDoesNotPayTheQuote() =
        runBlocking {
            assertFalse(memoNoteProposal(note = note(address = "u1othermemo")).pays(mayaQuote))
        }

    /** A deposit without the memo note, a single output to the vault or to the unified address, is ignored. */
    @Test
    fun aDepositWithoutTheMemoNoteDoesNotPayTheQuote() =
        runBlocking {
            assertFalse(memoNoteProposal(note = null).pays(mayaQuote))
            assertFalse(memoNoteProposal(note = null, memo = MEMO).pays(mayaQuote))
            assertFalse(singleOutputProposal(mayaQuote, destination = MAYA_UA, memo = MEMO).pays(mayaQuote))
        }

    @Test
    fun aMemoOnTheVaultOutputDoesNotPayTheQuote() =
        runBlocking {
            assertFalse(memoNoteProposal(memo = MEMO).pays(mayaQuote))
        }

    @Test
    fun aSingleOutputDepositStillPaysAQuoteWithoutAMemoNoteAddress() =
        runBlocking {
            assertTrue(singleOutputProposal(nearQuote, destination = "t1neardeposit", memo = "").pays(nearQuote))
            assertFalse(singleOutputProposal(nearQuote, destination = "t1neardeposit", memo = "x").pays(nearQuote))
        }

    @Test
    fun aMemoNoteDepositNeverPaysAQuoteWithoutAMemoNoteAddress() =
        runBlocking {
            val nearDeposit =
                singleOutputProposal(nearQuote, destination = "t1neardeposit", memo = "").copy(memoNote = note())

            assertFalse(nearDeposit.pays(nearQuote))
        }

    private suspend fun memoNoteProposal(
        vault: String = VAULT,
        amount: Zatoshi = Zatoshi(AMOUNT),
        memo: String = "",
        note: SwapDepositPayment? = note(),
    ) = ExactInputSwapTransactionProposal(
        destination = WalletAddress.Transparent.new(vault),
        amount = amount,
        memo = Memo(memo),
        proposal = mockk<Proposal>(relaxed = true),
        quote = mayaQuote,
        memoNote = note,
    )

    private suspend fun singleOutputProposal(
        quote: FakeSwapQuote,
        destination: String,
        memo: String,
    ) = ExactInputSwapTransactionProposal(
        destination = WalletAddress.Unified.new(destination),
        amount = Zatoshi(AMOUNT),
        memo = Memo(memo),
        proposal = mockk<Proposal>(relaxed = true),
        quote = quote,
    )

    private fun note(
        address: String = MAYA_UA,
        amount: Zatoshi = Zatoshi(0L),
        memo: String? = MEMO,
    ) = SwapDepositPayment(address = address, amount = amount, memo = memo)
}

private const val AMOUNT = 200_000L

private const val VAULT = "t1mayavault"

private const val MAYA_UA = "u1mayamemo"

private const val MEMO = "=:ETH.USDC:0xdestination/u1refund:213858300/3/0:_/nc:15/0"
