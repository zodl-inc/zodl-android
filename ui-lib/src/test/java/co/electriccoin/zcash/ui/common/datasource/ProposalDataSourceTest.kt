package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.Broadcaster
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.PcztException
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.fixture.WalletAddressFixture
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionSizeBound
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.ZecSend
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.LedgerMemoNoteDepositException
import co.electriccoin.zcash.ui.common.model.LedgerZeroValueSendException
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.isProposalTooLarge
import co.electriccoin.zcash.ui.common.provider.SignerCapabilities
import co.electriccoin.zcash.ui.common.provider.SignerCapabilitiesProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.zecdev.zip321.ZIP321
import org.zecdev.zip321.parser.ParserContext
import java.nio.ByteBuffer
import java.util.Base64
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The proposal failure mapping the app relies on: since MOB-1723 the SDK reports an
 * insufficient-funds proposal failure and a PCZT-unsupported (TEX) proposal as dedicated types, so
 * this layer maps purely by type - no error-message matching anywhere.
 */
class ProposalDataSourceTest {
    private val account =
        mockk<ZodlAccount> {
            every { sdkAccount } returns mockk(relaxed = true)
            every { isSpendable } returns true
        }

    private val ledgerAccount =
        mockk<LedgerAccount> {
            every { sdkAccount } returns mockk(relaxed = true)
            every { isSpendable } returns true
        }

    private val bound = TransactionSizeBound(maxShieldedActions = 42)
    private val signerCapabilities =
        mockk<SignerCapabilitiesProvider> {
            coEvery { forAccount(any()) } returns SignerCapabilities(bound)
        }

    @Test
    fun sdkInsufficientFundsBecomesTheAppInsufficientFundsException() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val sdkException = TransactionEncoderException.InsufficientFundsException(RuntimeException("raw"))
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) } throws sdkException

            val thrown =
                assertFailsWith<InsufficientFundsException> {
                    dataSource(synchronizer).createProposal(account, send())
                }

            assertTrue(thrown.causeChain().any { it === sdkException })
        }

    @Test
    fun anUnmatchedProposalFailureBecomesTransactionProposalNotCreated() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val sdkException = TransactionEncoderException.ProposalFromParametersException(RuntimeException("raw"))
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) } throws sdkException

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createProposal(account, send())
                }

            assertSame(sdkException, thrown.cause)
        }

    @Test
    fun anArbitraryFailureBecomesTransactionProposalNotCreated() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val raw = RuntimeException("anything")
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) } throws raw

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createProposal(account, send())
                }

            assertSame(raw, thrown.cause)
        }

    @Test
    fun anAlreadyMappedFailureIsRethrownWithoutDoubleWrapping() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val alreadyMapped = TransactionProposalNotCreatedException(IllegalArgumentException("Invalid ZIP321 URI"))
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) } throws alreadyMapped

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createProposal(account, send())
                }

            assertSame(alreadyMapped, thrown)
        }

    @Test
    fun aRegularProposalIsProposedWithinTheSignersBound() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), bound) } returns
                proposalPaying(Zatoshi(AMOUNT))

            dataSource(synchronizer).createProposal(account, send())

            coVerify(exactly = 1) { synchronizer.proposeTransfer(any(), any(), any(), any(), bound) }
        }

    /**
     * Review shows the form's amount, so a proposal that pays anything else is refused (MOB-2999).
     */
    @Test
    fun aRegularProposalThatDoesNotPayTheFormsAmountIsRefused() =
        runBlocking {
            listOf(Zatoshi(AMOUNT - 1), Zatoshi(AMOUNT + 1), Zatoshi(0)).forEach { paid ->
                val synchronizer = sdkSynchronizer()
                coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) } returns proposalPaying(paid)

                val thrown =
                    assertFailsWith<TransactionProposalNotCreatedException>(paid.toString()) {
                        dataSource(synchronizer).createProposal(account, send())
                    }

                assertTrue(thrown.cause is IllegalStateException, paid.toString())
            }
        }

    @Test
    fun aRegularProposalThatPaysTheFormsAmountIsKept() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val proposal = proposalPaying(Zatoshi(AMOUNT))
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) } returns proposal

            val created = dataSource(synchronizer).createProposal(account, send())

            assertSame(proposal, created.proposal)
            assertEquals(Zatoshi(AMOUNT), created.amount)
        }

    @Test
    fun aSwapProposalIsProposedWithinTheSignersBound() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), bound) } returns mockk()

            dataSource(synchronizer).createExactInputProposal(account, send(), mockk())
            dataSource(synchronizer).createExactOutputProposal(account, send(), mockk())

            coVerify(exactly = 2) { synchronizer.proposeTransfer(any(), any(), any(), any(), bound) }
        }

    @Test
    fun aProposalOverTheBoundSurfacesTheSdkTooLargeFailure() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val tooLarge = TransactionEncoderException.ProposalTooLargeException(RuntimeException("raw"))
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), bound) } throws tooLarge

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createProposal(account, send())
                }

            assertTrue(thrown.isProposalTooLarge())
        }

    @Test
    fun theBoundIsAskedForAtEveryProposal() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val scarce = TransactionSizeBound(maxShieldedActions = TransactionSizeBound.MIN_PROVING_ACTIONS)
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) } returns
                proposalPaying(Zatoshi(AMOUNT))
            coEvery { signerCapabilities.forAccount(any()) } returns SignerCapabilities(bound) andThen
                SignerCapabilities(scarce)

            dataSource(synchronizer).createProposal(account, send())
            dataSource(synchronizer).createProposal(account, send())

            coVerifyOrder {
                synchronizer.proposeTransfer(any(), any(), any(), any(), bound)
                synchronizer.proposeTransfer(any(), any(), any(), any(), scarce)
            }
        }

    @Test
    fun aPcztIsCreatedWithTheBoundTheCallerGives() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            coEvery { synchronizer.createPcztFromProposal(any(), any(), bound) } returns mockk()

            dataSource(synchronizer).createPcztFromProposal(account, mockk<Proposal>(), bound)

            coVerify(exactly = 1) { synchronizer.createPcztFromProposal(any(), any(), bound) }
        }

    @Test
    fun aPcztIsConsensusBoundedWhenTheCallerSaysSo() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            coEvery {
                synchronizer.createPcztFromProposal(any(), any(), TransactionSizeBound.CONSENSUS)
            } returns mockk()

            dataSource(synchronizer).createPcztFromProposal(account, mockk<Proposal>(), TransactionSizeBound.CONSENSUS)

            coVerify(exactly = 1) {
                synchronizer.createPcztFromProposal(any(), any(), TransactionSizeBound.CONSENSUS)
            }
        }

    @Test
    fun transactionsAreCreatedWithTheBoundTheCallerGives() =
        runBlocking {
            val broadcaster = mockk<Broadcaster>()
            val synchronizer = sdkSynchronizer { every { this@sdkSynchronizer.broadcaster } returns broadcaster }
            coEvery { broadcaster.createProposedTransactions(any(), any(), any(), any(), bound) } returns emptyList()

            val result =
                dataSource(synchronizer).submitTransaction(
                    mockk<Proposal>(),
                    account,
                    FirstClassByteArray(byteArrayOf(1)),
                    bound
                )

            coVerify(exactly = 1) { broadcaster.createProposedTransactions(any(), any(), any(), any(), bound) }
            assertTrue(result is SubmitResult.Failure)
        }

    /**
     * The multi-step rejection must reach the caller untouched: only
     * [co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository] knows whether the
     * proposal pays a TEX address and may therefore remap it to [TexUnsupportedOnKSException].
     */
    @Test
    fun aMultiStepProposalFailurePropagatesUntouched() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val sdkException = PcztException.MultiStepProposalUnsupportedException()
            coEvery { synchronizer.createPcztFromProposal(any(), any(), any()) } throws sdkException

            val thrown =
                assertFailsWith<PcztException.MultiStepProposalUnsupportedException> {
                    dataSource(synchronizer).createPcztFromProposal(account, mockk<Proposal>(), bound)
                }

            assertTrue(thrown.causeChain().any { it === sdkException })
        }

    @Test
    fun anyOtherPcztFailurePropagatesUntouched() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val raw = RuntimeException("PCZT creation failed")
            coEvery { synchronizer.createPcztFromProposal(any(), any(), any()) } throws raw

            val thrown =
                assertFailsWith<RuntimeException> {
                    dataSource(synchronizer).createPcztFromProposal(account, mockk<Proposal>(), bound)
                }

            assertTrue(thrown.causeChain().any { it === raw })
        }

    @Test
    fun aMultiPaymentZip321UriIsRefusedBeforeTheSdkIsAsked() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            coEvery { synchronizer.validateAddress(any()) } returns AddressType.Unified
            coEvery { synchronizer.isTPQAddress(any()) } returns false
            val address = WalletAddressFixture.UNIFIED_ADDRESS_STRING
            val uris =
                listOf(
                    "zcash:$address?amount=0.001&address.1=$TRANSPARENT&amount.1=10",
                    "zcash:?address.3=$address&amount.3=1&address.7=$TRANSPARENT&amount.7=2",
                    "zcash:$address?amount=1&address.1=$address&amount.1=2"
                )

            for (uri in uris) {
                assertFailsWith<TransactionProposalNotCreatedException>(uri) {
                    dataSource(synchronizer).createZip321Proposal(account, uri)
                }
            }

            coVerify(exactly = 0) { synchronizer.proposeFulfillingPaymentUri(any(), any(), any()) }
            coVerify(exactly = 0) { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) }
        }

    @Test
    fun aSinglePaymentZip321UriIsProposedWithinTheSignersBound() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val proposal = proposalPaying(Zatoshi(150_000_000L))
            val address = WalletAddressFixture.UNIFIED_ADDRESS_STRING
            val uri = "zcash:$address?amount=1.5&memo=SGk"
            coEvery { synchronizer.validateAddress(address) } returns AddressType.Unified
            coEvery { synchronizer.isTPQAddress(address) } returns false
            coEvery { synchronizer.proposeFulfillingPaymentUri(any(), uri, bound) } returns proposal

            val result = dataSource(synchronizer).createZip321Proposal(account, uri)

            assertEquals(address, result.destination.address)
            assertEquals(Zatoshi(150_000_000L), result.amount)
            assertEquals("Hi", result.memo.value)
            assertSame(proposal, result.proposal)
            coVerify(exactly = 1) { synchronizer.proposeFulfillingPaymentUri(any(), uri, bound) }
        }

    /**
     * The SDK's Rust ZIP-321 parser and the Kotlin one may read an unusual key spelling or an unknown parameter
     * differently. Each such URI is either refused on the Kotlin side before the SDK is asked, or proposed from the
     * canonical rebuild of the one payment the Kotlin parser saw, never from the URI as scanned.
     */
    @Test
    fun aZip321UriTheParsersMightReadDifferentlyIsRefusedOrProposedFromTheCanonicalUri() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val address = WalletAddressFixture.UNIFIED_ADDRESS_STRING
            val proposed = mutableListOf<String>()
            coEvery { synchronizer.validateAddress(any()) } returns AddressType.Unified
            coEvery { synchronizer.isTPQAddress(any()) } returns false
            coEvery {
                synchronizer.proposeFulfillingPaymentUri(any(), capture(proposed), bound)
            } returns proposalPaying(Zatoshi(100_000_000L))
            val refused =
                listOf(
                    "zcash:?address=$address&amount=1&ADDRESS.1=$TRANSPARENT&AMOUNT.1=2",
                    "zcash:$address?amount=1&address%2E1=$TRANSPARENT&amount%2E1=2",
                    "zcash:$address?amount=1&address%2e1=$TRANSPARENT",
                    "zcash:?address=$address&address=$TRANSPARENT&amount=1",
                    "zcash:?address=$address&amount=1&address=$address",
                    "zcash:$address?amount=1&req-split=$TRANSPARENT",
                    "zcash:$address?amount=1&split.1=$TRANSPARENT",
                )
            val acceptedAsSingle =
                listOf(
                    "zcash:$address?amount=1&ADDRESS=$TRANSPARENT&AMOUNT=2",
                    "zcash:$address?amount=1&Address=$TRANSPARENT",
                    "zcash:$address?amount=1&split=$TRANSPARENT&also-pay=$TRANSPARENT",
                    "zcash:?amount=1&label=Shop&message=Thanks&address=$address",
                    "zcash:?address.1=$address&amount.1=1",
                )

            for (uri in refused) {
                assertFailsWith<TransactionProposalNotCreatedException>(uri) {
                    dataSource(synchronizer).createZip321Proposal(account, uri)
                }
            }
            coVerify(exactly = 0) { synchronizer.proposeFulfillingPaymentUri(any(), any(), any()) }

            for (uri in acceptedAsSingle) {
                dataSource(synchronizer).createZip321Proposal(account, uri)
            }

            assertEquals(List(acceptedAsSingle.size) { "zcash:$address?amount=1" }, proposed)
        }

    @Test
    fun aBinaryMemoReachesTheCanonicalUriByteForByte() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val address = WalletAddressFixture.UNIFIED_ADDRESS_STRING
            val memo = byteArrayOf(0xFF.toByte(), 0x00, 0xC3.toByte(), 0x28, 0x80.toByte(), 0xFE.toByte(), 0x3E, 0x3F)
            assertTrue(runCatching { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(memo)) }.isFailure)
            val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(memo)
            val proposed = slot<String>()
            coEvery { synchronizer.validateAddress(any()) } returns AddressType.Unified
            coEvery { synchronizer.isTPQAddress(any()) } returns false
            coEvery {
                synchronizer.proposeFulfillingPaymentUri(any(), capture(proposed), bound)
            } returns proposalPaying(Zatoshi(200_000L))

            dataSource(synchronizer).createZip321Proposal(account, "zcash:$address?memo=$encoded&amount=0.002")

            assertEquals("zcash:$address?amount=0.002&memo=$encoded", proposed.captured)
            val reparsed =
                assertIs<ZIP321.ParserResult.Request>(ZIP321.request(proposed.captured, ParserContext.MAINNET, null))
            assertContentEquals(
                memo,
                reparsed.paymentRequest.payments
                    .single()
                    .memo
                    ?.data
            )
        }

    /**
     * The zip321 renderer rounds an amount to eight significant digits, so the canonical URI writes the amount
     * itself: what the SDK proposes and what the review screen shows are the requested amount to the zatoshi.
     */
    @Test
    fun anAmountOfMoreThanEightSignificantDigitsIsProposedAndShownExactly() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val address = WalletAddressFixture.UNIFIED_ADDRESS_STRING
            val proposed = slot<String>()
            coEvery { synchronizer.validateAddress(any()) } returns AddressType.Unified
            coEvery { synchronizer.isTPQAddress(any()) } returns false
            coEvery {
                synchronizer.proposeFulfillingPaymentUri(any(), capture(proposed), bound)
            } returns proposalPaying(Zatoshi(1_234_567_891L))

            val result = dataSource(synchronizer).createZip321Proposal(account, "zcash:$address?amount=12.34567891")

            assertEquals("zcash:$address?amount=12.34567891", proposed.captured)
            assertEquals(Zatoshi(1_234_567_891L), result.amount)
        }

    @Test
    fun aProposalThatDoesNotPayTheShownAmountIsRefused() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val address = WalletAddressFixture.UNIFIED_ADDRESS_STRING
            coEvery { synchronizer.validateAddress(any()) } returns AddressType.Unified
            coEvery { synchronizer.isTPQAddress(any()) } returns false
            coEvery {
                synchronizer.proposeFulfillingPaymentUri(any(), any(), bound)
            } returns proposalPaying(Zatoshi(1_100_000_000L))

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createZip321Proposal(account, "zcash:$address?amount=1")
                }

            assertTrue(thrown.cause is IllegalStateException)
        }

    /**
     * Ledger Zcash app 3.11.1 and later never shows a zero-value shielded output, so a Ledger
     * account is refused a 0 ZEC send before the SDK is asked for any proposal.
     */
    @Test
    fun aZeroValueSendFromALedgerAccountIsRefusedBeforeTheSdkIsAsked() =
        runBlocking {
            val synchronizer = sdkSynchronizer()

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createProposal(ledgerAccount, send(amount = Zatoshi(0L)))
                }

            assertIs<LedgerZeroValueSendException>(thrown.cause)
            coVerify(exactly = 0) { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) }
        }

    @Test
    fun aNonZeroSendFromALedgerAccountIsProposed() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) } returns
                proposalPaying(Zatoshi(1L))

            dataSource(synchronizer).createProposal(ledgerAccount, send(amount = Zatoshi(1L)))

            coVerify(exactly = 1) { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) }
        }

    @Test
    fun aZeroValueSendFromASoftwareAccountIsStillProposed() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) } returns
                proposalPaying(Zatoshi(0L))

            dataSource(synchronizer).createProposal(account, send(amount = Zatoshi(0L)))

            coVerify(exactly = 1) { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) }
        }

    @Test
    fun aZeroValueZip321PaymentFromALedgerAccountIsRefusedBeforeTheSdkIsAsked() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val uri = "zcash:${WalletAddressFixture.UNIFIED_ADDRESS_STRING}?amount=0&memo=SGk"

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createZip321Proposal(ledgerAccount, uri)
                }

            assertIs<LedgerZeroValueSendException>(thrown.cause)
            coVerify(exactly = 0) { synchronizer.proposeFulfillingPaymentUri(any(), any(), any()) }
        }

    /**
     * Swap and pay proposals pay the quote's ZEC amount, so a Ledger account is refused a zero one
     * before the SDK is asked, for both the exact-input and the exact-output direction.
     */
    @Test
    fun aZeroValueSwapOrPayFromALedgerAccountIsRefusedBeforeTheSdkIsAsked() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val zero = send(amount = Zatoshi(0L))

            val input =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createExactInputProposal(ledgerAccount, zero, mockk())
                }
            val output =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createExactOutputProposal(ledgerAccount, zero, mockk())
                }

            assertIs<LedgerZeroValueSendException>(input.cause)
            assertIs<LedgerZeroValueSendException>(output.cause)
            coVerify(exactly = 0) { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) }
        }

    /**
     * A memo note deposit always carries a zero-valued output holding the swap's memo, which a Ledger signs without
     * showing it, so a Ledger account is refused it before the SDK is asked, however the request got here.
     */
    @Test
    fun aMemoNoteDepositFromALedgerAccountIsRefusedBeforeTheSdkIsAsked() =
        runBlocking {
            val synchronizer = sdkSynchronizer()

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createExactInputMemoNoteProposal(ledgerAccount, memoNoteRequest(), mockk())
                }

            assertIs<LedgerMemoNoteDepositException>(thrown.cause)
            coVerify(exactly = 0) { synchronizer.proposeFulfillingPaymentUri(any(), any(), any()) }
            coVerify(exactly = 0) { synchronizer.validateAddress(any()) }
            coVerify(exactly = 0) { signerCapabilities.forAccount(any()) }
        }

    @Test
    fun aNonZeroSwapOrPayFromALedgerAccountIsProposed() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) } returns mockk()

            dataSource(synchronizer).createExactInputProposal(ledgerAccount, send(amount = Zatoshi(1L)), mockk())
            dataSource(synchronizer).createExactOutputProposal(ledgerAccount, send(amount = Zatoshi(1L)), mockk())

            coVerify(exactly = 2) { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) }
        }

    @Test
    fun aZeroValueSwapOrPayFromASoftwareAccountIsStillProposed() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) } returns mockk()

            dataSource(synchronizer).createExactInputProposal(account, send(amount = Zatoshi(0L)), mockk())
            dataSource(synchronizer).createExactOutputProposal(account, send(amount = Zatoshi(0L)), mockk())

            coVerify(exactly = 2) { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) }
        }

    private fun proposalPaying(amount: Zatoshi): Proposal = mockk { every { totalPaymentAmount() } returns amount }

    /**
     * A memo note deposit is proposed from the very ZIP-321 request it was given, within the signer's size bound
     * like every other swap deposit, and the proposal records what that request pays: the value to the vault as its
     * destination and amount without a memo, and the zero-valued memo note, so [pays] checks what the SDK proposed.
     */
    @Test
    fun aMemoNoteDepositIsProposedFromItsRequestAndRecordsBothPayments() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val sdkProposal = proposalPaying(Zatoshi(AMOUNT))
            val uri = memoNoteRequest()
            coEvery { synchronizer.validateAddress(VAULT) } returns AddressType.Transparent
            coEvery { synchronizer.proposeFulfillingPaymentUri(any(), uri, bound) } returns sdkProposal

            val proposal = dataSource(synchronizer).createExactInputMemoNoteProposal(account, uri, mockk())

            assertIs<WalletAddress.Transparent>(proposal.destination)
            assertEquals(VAULT, proposal.destination.address)
            assertEquals(Zatoshi(AMOUNT), proposal.amount)
            assertEquals("", proposal.memo.value)
            assertSame(sdkProposal, proposal.proposal)
            assertEquals(SwapDepositPayment(address = MAYA_UA, amount = Zatoshi(0L), memo = MEMO), proposal.memoNote)
            coVerify(exactly = 1) { synchronizer.proposeFulfillingPaymentUri(any(), uri, bound) }
        }

    /**
     * A swap flow builds NEAR's single-send deposit or Maya's two-output one, as the fallback picks, and both are held
     * to the one size bound of the account's signer, so falling back never proposes a deposit the signer cannot take.
     */
    @Test
    fun theNearAndTheMayaDepositOfOneFlowAreHeldToOneBound() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val uri = memoNoteRequest()
            val nearBound = slot<TransactionSizeBound>()
            val mayaBound = slot<TransactionSizeBound>()
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any(), capture(nearBound)) } returns mockk()
            coEvery { synchronizer.validateAddress(VAULT) } returns AddressType.Transparent
            coEvery { synchronizer.proposeFulfillingPaymentUri(any(), uri, capture(mayaBound)) } returns
                proposalPaying(Zatoshi(AMOUNT))
            val dataSource = dataSource(synchronizer)

            dataSource.createExactInputProposal(account, send(), mockk())
            dataSource.createExactInputMemoNoteProposal(account, uri, mockk())

            assertEquals(bound, nearBound.captured)
            assertEquals(nearBound.captured, mayaBound.captured)
            coVerify(exactly = 2) { signerCapabilities.forAccount(account) }
        }

    /**
     * The SDK's proposal must pay exactly what the request asks, the vault's value plus the zero-valued memo note,
     * or it is refused like a ZIP-321 send that does not pay its shown amount.
     */
    @Test
    fun aMemoNoteProposalThatDoesNotPayTheRequestedAmountIsRefused() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val uri = memoNoteRequest()
            coEvery { synchronizer.validateAddress(VAULT) } returns AddressType.Transparent
            coEvery {
                synchronizer.proposeFulfillingPaymentUri(any(), uri, bound)
            } returns proposalPaying(Zatoshi(AMOUNT + 1))

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createExactInputMemoNoteProposal(account, uri, mockk())
                }

            assertTrue(thrown.cause is IllegalStateException)
        }

    /** A memo note deposit over the signer's size bound surfaces the SDK's too-large failure, as a send does. */
    @Test
    fun aMemoNoteDepositOverTheBoundSurfacesTheSdkTooLargeFailure() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            val tooLarge = TransactionEncoderException.ProposalTooLargeException(RuntimeException("raw"))
            val uri = memoNoteRequest()
            coEvery { synchronizer.validateAddress(VAULT) } returns AddressType.Transparent
            coEvery { synchronizer.proposeFulfillingPaymentUri(any(), uri, bound) } throws tooLarge

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createExactInputMemoNoteProposal(account, uri, mockk())
                }

            assertTrue(thrown.isProposalTooLarge())
        }

    /** A request that is not the two payments of a memo note deposit is never proposed. */
    @Test
    fun aRequestThatIsNotATwoPaymentDepositIsNeverProposed() =
        runBlocking {
            val synchronizer = sdkSynchronizer()
            coEvery { synchronizer.validateAddress(any()) } returns AddressType.Transparent
            val singlePayment = "zcash:$VAULT?amount=0.001"

            assertFailsWith<TransactionProposalNotCreatedException> {
                dataSource(synchronizer).createExactInputMemoNoteProposal(account, singlePayment, mockk())
            }
            coVerify(exactly = 0) { synchronizer.proposeFulfillingPaymentUri(any(), any(), any()) }
        }

    /**
     * The exception a coroutine hands back can be a stack-trace-recovered copy rather than the very
     * instance that was thrown, so identity is asserted against the whole cause chain.
     */
    private fun Throwable.causeChain(): Sequence<Throwable> = generateSequence(this) { it.cause }

    /** A synchronizer for which no address is PQ-only, unless the test stubs one later. */
    private fun sdkSynchronizer(block: Synchronizer.() -> Unit = {}): Synchronizer =
        mockk {
            coEvery { isTPQAddress(any()) } returns false
            block()
        }

    private fun dataSource(synchronizer: Synchronizer): ProposalDataSource =
        ProposalDataSourceImpl(
            synchronizerProvider = mockk { coEvery { getSynchronizer() } returns synchronizer },
            persistableWalletProvider = mockk(),
            signerCapabilitiesProvider = signerCapabilities
        )

    private suspend fun send(amount: Zatoshi = Zatoshi(AMOUNT)): ZecSend =
        ZecSend(
            destination = WalletAddress.Unified.new(RECIPIENT),
            amount = amount,
            memo = Memo(""),
            proposal = null
        )

    private fun memoNoteRequest() =
        SwapMemoNoteDepositRequest.uri(
            vaultAddress = VAULT,
            amount = Zatoshi(AMOUNT),
            memoAddress = MAYA_UA,
            memo = MEMO,
            context = ParserContext.MAINNET
        )

    private companion object {
        const val RECIPIENT = "recipient"
        const val AMOUNT = 100_000L
        const val VAULT = "t1bRYLAuvtUspdxYJmYSHtoHVYbzDNHpy6r"
        const val MAYA_UA =
            "u1fcwchlpy2u0t9hdl8wcku8dmvrhwz6lk0jwj2z56ylxhacpn9jnx5sgftx8kv7s97ay37gclcm495panxkz0pyq5479s7vn" +
                "r90a03sdppp4mupw6vmesh7sf2ym99f4gjl9utaw4eyup53vn7hthu7shms0ct79876xtjk7r8qg4p582"
        const val MEMO = "=:ETH.USDC:0xdestination/u1refund:213858300/3/0:_/nc:15/0"
        const val TRANSPARENT = "t1gXqfSSQt6WfpwyuCU3Wi7sSVZ66DYQ3Po"
    }
}
