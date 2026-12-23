package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.fixture.WalletAddressFixture
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.Zip321TransactionProposal
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase.Zip321ParseUriValidation
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.reviewtransaction.ReviewTransactionArgs
import co.electriccoin.zcash.ui.screen.scan.ScanArgs
import co.electriccoin.zcash.ui.screen.scan.ScanFlow
import co.electriccoin.zcash.ui.screen.send.Send
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.zecdev.zip321.ZIP321
import org.zecdev.zip321.model.PaymentRequest
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Exercises the shipped ZIP321 parser, not a parser mock. Vectors follow ZIP 321's
 * amount, memo, indexed payment and required-parameter rules: https://zips.z.cash/zip-0321.
 * Only SDK/JNI address validation is mocked, so no wallet, network or native library is needed.
 */
class Zip321ParseUriValidationUseCaseTest {
    private val address = WalletAddressFixture.UNIFIED_ADDRESS_STRING
    private val synchronizer = mockk<Synchronizer>()
    private val provider = mockk<SynchronizerProvider>()

    private fun parser(valid: Boolean = true): Zip321ParseUriValidationUseCase {
        coEvery { provider.getSynchronizer() } returns synchronizer
        coEvery { synchronizer.validateAddress(any()) } returns
            if (valid) AddressType.Unified else AddressType.Invalid("fixture rejected by SDK")
        return Zip321ParseUriValidationUseCase(provider)
    }

    @Test
    fun addressOnlyReturnsSingleAddressAndCallsSdkValidation() =
        runTest {
            assertEquals(Zip321ParseUriValidation.SingleAddress(address), parser()("zcash:$address"))
            coVerify(atLeast = 1) { synchronizer.validateAddress(address) }
        }

    @Test
    fun validRequestPreservesUriAmountMemoLabelAndMessage() =
        runTest {
            val memo = "Coffee 🎉"
            val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(memo.toByteArray())
            val uri = "zcash:$address?amount=1.00000001&memo=$encoded&label=Coffee%20shop&message=Thank%20you"
            val result = assertIs<Zip321ParseUriValidation.Valid>(parser()(uri))
            assertEquals(uri, result.zip321Uri)
            val payment = result.payment.payments.single()
            assertEquals(address, payment.recipientAddress.value)
            // toString exposes the stored zatoshi value. The dependency's display helper
            // toZecValueString uses an eight-significant-digit MathContext and loses precision.
            assertEquals("100000001", payment.nonNegativeAmount?.toString())
            assertEquals(memo, payment.memo?.data?.decodeToString())
            assertEquals("Coffee shop", payment.label)
            assertEquals("Thank you", payment.message)
        }

    @Test
    fun validAmountBoundariesAreNotRounded() =
        runTest {
            val parse = parser()
            for (amount in listOf("0", "0.00000001", "1.00000001", "21000000")) {
                val result = assertIs<Zip321ParseUriValidation.Valid>(parse("zcash:$address?amount=$amount"))
                assertEquals(
                    amount
                        .toBigDecimal()
                        .movePointRight(8)
                        .longValueExact()
                        .toString(),
                    result.payment.payments
                        .single()
                        .nonNegativeAmount
                        ?.toString()
                )
            }
        }

    @Test
    fun malformedAndOutOfRangeAmountsAreRejected() =
        runTest {
            val parse = parser()
            for (amount in listOf("-1", "21000001", "0.123456789", "50,000.00", "abc")) {
                assertEquals(Zip321ParseUriValidation.Invalid, parse("zcash:$address?amount=$amount"), amount)
            }
        }

    @Test
    fun duplicateParametersAndUnknownRequiredParametersAreRejected() =
        runTest {
            val parse = parser()
            for (query in listOf("amount=1&amount=2", "label=A&label=B", "req-unsupported=value")) {
                assertEquals(Zip321ParseUriValidation.Invalid, parse("zcash:$address?$query"), query)
            }
        }

    @Test
    fun malformedUrisAndMissingIndexedRecipientsAreRejected() =
        runTest {
            val parse = parser()
            for (uri in listOf("", "https://example.com", "zcash:", "zcash:?amount=1", "zcash:$address?amount.1=1")) {
                assertEquals(Zip321ParseUriValidation.Invalid, parse(uri), uri)
            }
        }

    @Test
    fun wrongNetworkUnifiedAddressIsRejectedByTheSdkValidator() =
        runTest {
            val testnetAddress = "utest1" + "q".repeat(160)
            assertEquals(Zip321ParseUriValidation.Invalid, parser(valid = false)("zcash:$testnetAddress?amount=1"))
            coVerify(atLeast = 1) { synchronizer.validateAddress(testnetAddress) }
        }

    @Test
    fun wrongNetworkTransparentAddressIsRejectedBeforeSdkValidation() =
        runTest {
            val testnetAddress = "tm" + "q".repeat(34)
            assertEquals(Zip321ParseUriValidation.Invalid, parser()("zcash:$testnetAddress?amount=1"))
            coVerify(exactly = 0) { synchronizer.validateAddress(testnetAddress) }
        }

    @Test
    fun sdkRejectedAddressInvalidatesTheWholeRequest() =
        runTest {
            assertEquals(Zip321ParseUriValidation.Invalid, parser(valid = false)("zcash:$address?amount=1"))
        }

    @Test
    fun sdkValidationExceptionIsReturnedAsInvalid() =
        runTest {
            val parse = parser()
            coEvery { synchronizer.validateAddress(any()) } throws IllegalArgumentException("invalid encoding")
            assertEquals(Zip321ParseUriValidation.Invalid, parse("zcash:$address?amount=1"))
        }

    @Test
    fun memoByteLimitAndTransparentRecipientRulesAreEnforced() =
        runTest {
            val parse = parser()

            fun encoded(size: Int) = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(size) { 65 })
            assertIs<Zip321ParseUriValidation.Valid>(parse("zcash:$address?memo=${encoded(512)}"))
            assertEquals(Zip321ParseUriValidation.Invalid, parse("zcash:$address?memo=${encoded(513)}"))
            assertEquals(Zip321ParseUriValidation.Invalid, parse("zcash:$TRANSPARENT?memo=SGk"))
            assertEquals(Zip321ParseUriValidation.Invalid, parse("zcash:$address?memo=%%%"))
        }

    @Test
    fun nonUrlBase64MemoAcceptanceIsPinned() =
        runTest {
            // ZIP 321: memos are base64url without '=' padding, and '+', '/' and '='
            // "MUST NOT" be accepted. zip321 1.0.2 accepts all three as plain base64.
            // This pins the dependency divergence; a stricter release flips it on purpose.
            val parse = parser()
            val padded = Base64.getUrlEncoder().encodeToString("Hi!!".toByteArray())
            for (memo in listOf(padded, "SG+sbG8h", "SG/sbG8h")) {
                assertIs<Zip321ParseUriValidation.Valid>(parse("zcash:$address?memo=$memo"), memo)
            }
        }

    /**
     * ZIP 321: "There is no significance to the ordering of parameters, and paramindex values need not be
     * sequential." Such a request parses, and is refused because it asks for more than one payment.
     */
    @Test
    fun sparseAndReorderedPaymentIndicesAreRefusedAsMultiplePayments() =
        runTest {
            val parse = parser()
            for (uri in listOf(
                "zcash:$address?amount=1&address.5=$address&amount.5=2",
                "zcash:$address?amount.2=2&amount=1&address.2=$address"
            )) {
                assertEquals(Zip321ParseUriValidation.MultiplePayments, parse(uri), uri)
            }
        }

    @Test
    fun leadingZeroIndicesAndDuplicateIndexedParametersAreRejected() =
        runTest {
            val parse = parser()
            // ZIP 321: "A paramindex MUST NOT have leading zero(s)", and "There MUST NOT be
            // more than one occurrence of a given parameter and paramindex."
            for (query in listOf("address.02=$address&amount.02=1", "address.1=$address&amount.1=1&amount.1=2")) {
                assertEquals(Zip321ParseUriValidation.Invalid, parse("zcash:$address?amount=1&$query"), query)
            }
        }

    @Test
    fun amountGrammarEdgesArePinned() =
        runTest {
            val parse = parser()
            // Rejected, matching the ZIP 321 amount grammar: 1*DIGIT ["." 1*8DIGIT].
            for (amount in listOf("1e8", "0x10")) {
                assertEquals(Zip321ParseUriValidation.Invalid, parse("zcash:$address?amount=$amount"), amount)
            }
            // The grammar requires nonempty whole and fraction parts and allows no sign.
            // zip321 1.0.2 accepts these three anyway; this pins the dependency divergence.
            for (amount in listOf("1.", ".5", "+1")) {
                assertIs<Zip321ParseUriValidation.Valid>(parse("zcash:$address?amount=$amount"), amount)
            }
        }

    @Test
    fun multiPaymentTotalAboveMaxMoneyIsRefusedAsMultiplePayments() =
        runTest {
            val uri = "zcash:$address?amount=21000000&address.2=$address&amount.2=1"
            assertEquals(Zip321ParseUriValidation.MultiplePayments, parser()(uri))
        }

    @Test
    fun aHiddenSecondRecipientIsRefusedAsMultiplePayments() =
        runTest {
            val uri = "zcash:$address?amount=0.001&address.1=$TRANSPARENT&amount.1=10"
            assertEquals(Zip321ParseUriValidation.MultiplePayments, parser()(uri))
        }

    @Test
    fun indexedOnlyNonSequentialPaymentsAreRefusedAsMultiplePayments() =
        runTest {
            val uri = "zcash:?address.3=$address&amount.3=1&address.7=$TRANSPARENT&amount.7=2"
            assertEquals(Zip321ParseUriValidation.MultiplePayments, parser()(uri))
        }

    @Test
    fun theSameRecipientTwiceIsRefusedAsMultiplePayments() =
        runTest {
            val uri = "zcash:$address?amount=1&address.1=$address&amount.1=2&label.1=Second"
            assertEquals(Zip321ParseUriValidation.MultiplePayments, parser()(uri))
        }

    /**
     * ZIP 321 parameter names are case-sensitive and a paramindex is introduced by a literal ".", so neither an
     * uppercase nor a percent-encoded key can address a second payment. An indexed one leaves a payment without a
     * recipient and is rejected; an unindexed uppercase one is an unknown parameter of the one payment.
     */
    @Test
    fun encodedAndUppercaseKeysNeverAddAPayment() =
        runTest {
            val parse = parser()
            for (uri in listOf(
                "zcash:$address?amount=1&ADDRESS.1=$TRANSPARENT&AMOUNT.1=2",
                "zcash:$address?amount=1&address%2E1=$TRANSPARENT&amount%2E1=2",
                "zcash:$address?amount=1&address%2e1=$TRANSPARENT",
                "zcash:?address=$address&address=$TRANSPARENT&amount=1",
            )) {
                assertEquals(Zip321ParseUriValidation.Invalid, parse(uri), uri)
            }
            for (uri in listOf(
                "zcash:$address?amount=1&ADDRESS=$TRANSPARENT&AMOUNT=2",
                "zcash:$address?amount=1&split=$TRANSPARENT",
            )) {
                val result = assertIs<Zip321ParseUriValidation.Valid>(parse(uri), uri)
                assertEquals(
                    address,
                    result.payment.payments
                        .single()
                        .recipientAddress.value,
                    uri
                )
            }
        }

    @Test
    fun aMemoOrATexRecipientInAMultiPaymentRequestIsStillRefusedAsMultiplePayments() =
        runTest {
            val parse = parser()
            for (uri in listOf(
                "zcash:$address?amount=1&memo=SGk&address.1=$TEX&amount.1=2",
                "zcash:$TEX?amount=1&address.1=$address&amount.1=2&memo.1=SGk",
                "zcash:?address.1=$TEX&amount.1=1&address.2=$TEX&amount.2=2",
            )) {
                assertEquals(Zip321ParseUriValidation.MultiplePayments, parse(uri), uri)
            }
            assertEquals(
                Zip321ParseUriValidation.Invalid,
                parse("zcash:$address?amount=1&address.1=$TEX&amount.1=2&memo.1=SGk"),
            )
        }

    /**
     * The shipped parser cannot produce a request without payments: a URI without any parameter is refused as a
     * missing recipient, and any parameter makes a payment or fails. A zero-payment request is still not "more than
     * one payment", so it is pinned here through a stubbed parser.
     */
    @Test
    fun aRequestWithoutPaymentsIsInvalidNotMultiplePayments() =
        runTest {
            val parse = parser()
            mockkObject(ZIP321)
            try {
                every { ZIP321.request(any<String>(), any(), any()) } returns
                    ZIP321.ParserResult.Request(PaymentRequest(emptyList()))
                assertEquals(Zip321ParseUriValidation.Invalid, parse("zcash:$address?amount=1"))
            } finally {
                unmockkObject(ZIP321)
            }
        }

    @Test
    fun aSingleIndexedPaymentIsStillValid() =
        runTest {
            val uri = "zcash:?address.1=$address&amount.1=2"
            val result = assertIs<Zip321ParseUriValidation.Valid>(parser()(uri))
            assertEquals(
                address,
                result.payment.payments
                    .single()
                    .recipientAddress.value
            )
        }

    @Test
    fun scanningForwardsTheUriToTheSelectedAccountPipeline() =
        runTest {
            val uri = "zcash:$address?amount=3"
            val parsed = assertIs<Zip321ParseUriValidation.Valid>(parser()(uri))
            val wallets = listOf<WalletAccount>(mockk<ZodlAccount>(), mockk<KeystoneAccount>(), mockk<LedgerAccount>())
            for (account in wallets) {
                for (flow in listOf(ScanFlow.SEND, ScanFlow.HOMEPAGE)) {
                    val accounts = mockk<AccountDataSource>()
                    val software =
                        mockk<ZashiProposalRepository>(relaxed = true) {
                            every { transactionProposal } returns noProposal
                        }
                    val keystone =
                        mockk<KeystoneProposalRepository>(relaxed = true) {
                            every { transactionProposal } returns noProposal
                        }
                    val ledger =
                        mockk<LedgerProposalPipeline>(relaxed = true) {
                            every { transactionProposal } returns noProposal
                        }
                    val router = mockk<NavigationRouter>(relaxed = true)
                    val commands = router.recordCustomCommands { ScanArgs::class }
                    val prefill = mockk<PrefillSendUseCase>(relaxed = true)
                    val proposal = mockk<Zip321TransactionProposal>()
                    every { proposal.amount } returns Zatoshi(300_000_000)
                    every { proposal.destination.address } returns address
                    every { proposal.memo } returns Memo("fixture")
                    coEvery { accounts.getSelectedAccount() } returns account
                    coEvery { software.createZip321Proposal(uri) } returns proposal
                    coEvery { keystone.createZip321Proposal(uri) } returns proposal
                    coEvery { ledger.createZip321Proposal(uri) } returns proposal
                    OnZip321ScannedUseCase(
                        keystone,
                        ledger,
                        software,
                        accounts,
                        router,
                        prefill,
                        mockk(relaxed = true),
                    )(parsed, ScanArgs(flow))
                    coVerify(exactly = if (account is ZodlAccount) 1 else 0) { software.createZip321Proposal(uri) }
                    coVerify(exactly = if (account is KeystoneAccount) 1 else 0) { keystone.createZip321Proposal(uri) }
                    coVerify(exactly = if (account is LedgerAccount) 1 else 0) { ledger.createZip321Proposal(uri) }
                    coVerify(exactly = if (account is KeystoneAccount) 1 else 0) { keystone.createPCZTFromProposal() }
                    coVerify(exactly = if (account is LedgerAccount) 1 else 0) { ledger.createPCZTFromProposal() }
                    // The proposal's amount, address and memo reach the send form, and the
                    // flow lands on the review screen, for every account type and entry point.
                    coVerify(exactly = 1) {
                        prefill.request(
                            PrefillSendData.All(
                                amount = Zatoshi(300_000_000),
                                address = address,
                                fee = null,
                                memos = listOf("fixture"),
                            )
                        )
                    }
                    val opened =
                        if (flow == ScanFlow.HOMEPAGE) {
                            listOf(Send(), ReviewTransactionArgs)
                        } else {
                            listOf(ReviewTransactionArgs)
                        }
                    assertEquals(listOf<NavigationCommand>(NavigationCommand.Replace(opened)), commands)
                }
            }
        }

    @Test
    fun viewOnlyAccountScanNavigatesToErrorAndClearsEveryProposalPipeline() =
        runTest {
            val parsed = assertIs<Zip321ParseUriValidation.Valid>(parser()("zcash:$address?amount=1"))
            val accounts = mockk<AccountDataSource>()
            val software =
                mockk<ZashiProposalRepository>(relaxed = true) {
                    every { transactionProposal } returns noProposal
                }
            val keystone =
                mockk<KeystoneProposalRepository>(relaxed = true) {
                    every { transactionProposal } returns noProposal
                }
            val ledger =
                mockk<LedgerProposalPipeline>(relaxed = true) {
                    every { transactionProposal } returns noProposal
                }
            val router = mockk<NavigationRouter>(relaxed = true)
            val prefill = mockk<PrefillSendUseCase>(relaxed = true)
            val navigateToError = mockk<NavigateToErrorUseCase>(relaxed = true)
            coEvery { accounts.getSelectedAccount() } returns mockk<ViewOnlyAccount>()
            OnZip321ScannedUseCase(keystone, ledger, software, accounts, router, prefill, navigateToError)(
                parsed,
                ScanArgs(ScanFlow.HOMEPAGE)
            )
            coVerify(exactly = 1) { navigateToError(any(), any()) }
            verify(exactly = 1) { software.clear() }
            verify(exactly = 1) { keystone.clear() }
            verify(exactly = 1) { ledger.clear() }
            verify { prefill wasNot Called }
            verify { router wasNot Called }
        }

    private val noProposal = MutableStateFlow<TransactionProposal?>(null)

    private companion object {
        const val TRANSPARENT = "t1gXqfSSQt6WfpwyuCU3Wi7sSVZ66DYQ3Po"
        const val TEX = "tex1s2rt77ggv6q989lr49rkgzmh5slsksa9khdgte"
    }
}
