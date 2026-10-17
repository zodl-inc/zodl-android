package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.PcztException
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.ZecSend
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.model.ZashiAccount
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.zecdev.zip321.parser.ParserContext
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
        mockk<ZashiAccount> {
            every { sdkAccount } returns mockk(relaxed = true)
        }

    @Test
    fun sdkInsufficientFundsBecomesTheAppInsufficientFundsException() =
        runBlocking {
            val synchronizer = mockk<Synchronizer>()
            val sdkException = TransactionEncoderException.InsufficientFundsException(RuntimeException("raw"))
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any()) } throws sdkException

            val thrown =
                assertFailsWith<InsufficientFundsException> {
                    dataSource(synchronizer).createProposal(account, send())
                }

            assertTrue(thrown.causeChain().any { it === sdkException })
        }

    @Test
    fun anUnmatchedProposalFailureBecomesTransactionProposalNotCreated() =
        runBlocking {
            val synchronizer = mockk<Synchronizer>()
            val sdkException = TransactionEncoderException.ProposalFromParametersException(RuntimeException("raw"))
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any()) } throws sdkException

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createProposal(account, send())
                }

            assertSame(sdkException, thrown.cause)
        }

    @Test
    fun anArbitraryFailureBecomesTransactionProposalNotCreated() =
        runBlocking {
            val synchronizer = mockk<Synchronizer>()
            val raw = RuntimeException("anything")
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any()) } throws raw

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createProposal(account, send())
                }

            assertSame(raw, thrown.cause)
        }

    @Test
    fun anAlreadyMappedFailureIsRethrownWithoutDoubleWrapping() =
        runBlocking {
            val synchronizer = mockk<Synchronizer>()
            val alreadyMapped = TransactionProposalNotCreatedException(IllegalArgumentException("Invalid ZIP321 URI"))
            coEvery { synchronizer.proposeTransfer(any(), any(), any(), any()) } throws alreadyMapped

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createProposal(account, send())
                }

            assertSame(alreadyMapped, thrown)
        }

    /**
     * The multi-step rejection must reach the caller untouched: only
     * [co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository] knows whether the
     * proposal pays a TEX address and may therefore remap it to [TexUnsupportedOnKSException].
     */
    @Test
    fun aMultiStepProposalFailurePropagatesUntouched() =
        runBlocking {
            val synchronizer = mockk<Synchronizer>()
            val sdkException = PcztException.MultiStepProposalUnsupportedException()
            coEvery { synchronizer.createPcztFromProposal(any(), any()) } throws sdkException

            val thrown =
                assertFailsWith<PcztException.MultiStepProposalUnsupportedException> {
                    dataSource(synchronizer).createPcztFromProposal(account, mockk<Proposal>())
                }

            assertTrue(thrown.causeChain().any { it === sdkException })
        }

    @Test
    fun anyOtherPcztFailurePropagatesUntouched() =
        runBlocking {
            val synchronizer = mockk<Synchronizer>()
            val raw = RuntimeException("PCZT creation failed")
            coEvery { synchronizer.createPcztFromProposal(any(), any()) } throws raw

            val thrown =
                assertFailsWith<RuntimeException> {
                    dataSource(synchronizer).createPcztFromProposal(account, mockk<Proposal>())
                }

            assertTrue(thrown.causeChain().any { it === raw })
        }

    /**
     * A memo note deposit is proposed from the very ZIP-321 request it was given, and the proposal records what
     * that request pays: the value to the vault as its destination and amount without a memo, and the zero-valued
     * memo note, so [pays] checks what the SDK proposed.
     */
    @Test
    fun aMemoNoteDepositIsProposedFromItsRequestAndRecordsBothPayments() =
        runBlocking {
            val synchronizer = mockk<Synchronizer>()
            val sdkProposal = mockk<Proposal>()
            val uri = memoNoteRequest()
            coEvery { synchronizer.validateAddress(VAULT) } returns AddressType.Transparent
            coEvery { synchronizer.proposeFulfillingPaymentUri(any(), uri) } returns sdkProposal

            val proposal = dataSource(synchronizer).createExactInputMemoNoteProposal(account, uri, mockk())

            assertIs<WalletAddress.Transparent>(proposal.destination)
            assertEquals(VAULT, proposal.destination.address)
            assertEquals(Zatoshi(AMOUNT), proposal.amount)
            assertEquals("", proposal.memo.value)
            assertSame(sdkProposal, proposal.proposal)
            assertEquals(SwapDepositPayment(address = MAYA_UA, amount = Zatoshi(0L), memo = MEMO), proposal.memoNote)
            coVerify(exactly = 1) { synchronizer.proposeFulfillingPaymentUri(any(), uri) }
        }

    /** A request that is not the two payments of a memo note deposit is never proposed. */
    @Test
    fun aRequestThatIsNotATwoPaymentDepositIsNeverProposed() =
        runBlocking {
            val synchronizer = mockk<Synchronizer>()
            coEvery { synchronizer.validateAddress(any()) } returns AddressType.Transparent
            val singlePayment = "zcash:$VAULT?amount=0.001"

            assertFailsWith<TransactionProposalNotCreatedException> {
                dataSource(synchronizer).createExactInputMemoNoteProposal(account, singlePayment, mockk())
            }
            coVerify(exactly = 0) { synchronizer.proposeFulfillingPaymentUri(any(), any()) }
        }

    /**
     * The exception a coroutine hands back can be a stack-trace-recovered copy rather than the very
     * instance that was thrown, so identity is asserted against the whole cause chain.
     */
    private fun Throwable.causeChain(): Sequence<Throwable> = generateSequence(this) { it.cause }

    private fun dataSource(synchronizer: Synchronizer): ProposalDataSource =
        ProposalDataSourceImpl(
            synchronizerProvider = mockk { coEvery { getSynchronizer() } returns synchronizer },
            lightWalletEndpointProvider = mockk(),
            isServerSelectionAutomaticProvider = mockk(),
            persistableWalletProvider = mockk()
        )

    private suspend fun send(): ZecSend =
        ZecSend(
            destination = WalletAddress.Unified.new(RECIPIENT),
            amount = Zatoshi(AMOUNT),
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
    }
}
