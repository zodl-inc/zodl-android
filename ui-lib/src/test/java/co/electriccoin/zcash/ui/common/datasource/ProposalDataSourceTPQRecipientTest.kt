package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.fixture.WalletAddressFixture
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionSizeBound
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.ZcashNetwork
import cash.z.ecc.android.sdk.model.ZecSend
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.TPQRecipientRefusal
import co.electriccoin.zcash.ui.common.model.TPQRecipientRefusedException
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.SignerCapabilities
import co.electriccoin.zcash.ui.common.provider.SignerCapabilitiesProvider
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

/**
 * The proposal backstop for a PQ-only recipient (a unified address paid through a post-quantum ZIP 333 output): it is
 * refused for a Ledger or Keystone account before the SDK is asked, on every path to a proposal and
 * whatever subtype the caller typed its address as.
 */
class ProposalDataSourceTPQRecipientTest {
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
    fun aTPQOnlyRecipientIsProposedFromASoftwareAccountOnMainnetWithoutAMemo() =
        runBlocking {
            val synchronizer = sdkSynchronizer { every { network } returns ZcashNetwork.Mainnet }
            coEvery { synchronizer.proposeTransfer(any(), RECIPIENT, any(), "", bound) } returns
                proposalPaying(Zatoshi(AMOUNT))

            val result = dataSource(synchronizer).createProposal(account, tpqSend())

            assertIs<WalletAddress.TPQ>(result.destination)
            coVerify(exactly = 1) { synchronizer.proposeTransfer(any(), RECIPIENT, any(), "", bound) }
        }

    @Test
    fun aTPQOnlyRecipientIsRefusedForALedgerAccountBeforeTheSdkIsAsked() =
        runBlocking {
            val synchronizer = sdkSynchronizer { every { network } returns ZcashNetwork.Testnet }

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createProposal(ledgerAccount, tpqSend())
                }

            assertEquals(TPQRecipientRefusal.LEDGER, assertIs<TPQRecipientRefusedException>(thrown.cause).refusal)
            coVerify(exactly = 0) { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) }
        }

    @Test
    fun aTPQOnlyRecipientIsProposedFromASoftwareAccountOnTestnetWithoutAMemo() =
        runBlocking {
            val synchronizer = sdkSynchronizer { every { network } returns ZcashNetwork.Testnet }
            coEvery { synchronizer.proposeTransfer(any(), RECIPIENT, any(), "", bound) } returns
                proposalPaying(Zatoshi(AMOUNT))

            val result = dataSource(synchronizer).createProposal(account, tpqSend())

            assertIs<WalletAddress.TPQ>(result.destination)
            coVerify(exactly = 1) { synchronizer.proposeTransfer(any(), RECIPIENT, any(), "", bound) }
        }

    @Test
    fun aZip321RequestToATPQOnlyAddressHasATPQDestination() =
        runBlocking<Unit> {
            val synchronizer = sdkSynchronizer { every { network } returns ZcashNetwork.Testnet }
            val address = WalletAddressFixture.UNIFIED_ADDRESS_STRING
            val uri = "zcash:$address?amount=1.5"
            coEvery { synchronizer.validateAddress(address) } returns AddressType.Unified
            coEvery { synchronizer.isTPQAddress(address) } returns true
            coEvery { synchronizer.proposeFulfillingPaymentUri(any(), any(), bound) } returns
                proposalPaying(Zatoshi(150_000_000L))

            val result = dataSource(synchronizer).createZip321Proposal(account, uri)

            assertIs<WalletAddress.TPQ>(result.destination)
        }

    @Test
    fun aZip321RequestToATPQOnlyAddressIsRefusedForALedgerAccount() =
        runBlocking {
            val synchronizer = sdkSynchronizer { every { network } returns ZcashNetwork.Mainnet }
            val address = WalletAddressFixture.UNIFIED_ADDRESS_STRING
            coEvery { synchronizer.validateAddress(address) } returns AddressType.Unified
            coEvery { synchronizer.isTPQAddress(address) } returns true

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createZip321Proposal(ledgerAccount, "zcash:$address?amount=1.5")
                }

            assertEquals(TPQRecipientRefusal.LEDGER, assertIs<TPQRecipientRefusedException>(thrown.cause).refusal)
            coVerify(exactly = 0) { synchronizer.proposeFulfillingPaymentUri(any(), any(), any()) }
        }

    /**
     * A swap deposit or a Flexa payment reaches the data source with its PQ-only address typed as a plain unified
     * one, so the backstop asks the SDK rather than trusting the caller's subtype.
     */
    @Test
    fun aTPQOnlyRecipientTypedAsUnifiedIsRefusedForALedgerAccountBeforeTheSdkIsAsked() =
        runBlocking {
            val synchronizer = sdkSynchronizer { every { network } returns ZcashNetwork.Mainnet }
            coEvery { synchronizer.isTPQAddress(RECIPIENT) } returns true
            val dataSource = dataSource(synchronizer)

            val refusals =
                listOf(
                    assertFailsWith<TransactionProposalNotCreatedException> {
                        dataSource.createProposal(ledgerAccount, send())
                    },
                    assertFailsWith<TransactionProposalNotCreatedException> {
                        dataSource.createExactInputProposal(ledgerAccount, send(), mockk())
                    },
                    assertFailsWith<TransactionProposalNotCreatedException> {
                        dataSource.createExactOutputProposal(ledgerAccount, send(), mockk())
                    },
                )

            refusals.forEach {
                assertEquals(TPQRecipientRefusal.LEDGER, assertIs<TPQRecipientRefusedException>(it.cause).refusal)
            }
            coVerify(exactly = 0) { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) }
        }

    @Test
    fun aTPQOnlyRecipientTypedAsUnifiedIsRefusedForAKeystoneAccountOnTestnet() =
        runBlocking {
            val synchronizer = sdkSynchronizer { every { network } returns ZcashNetwork.Testnet }
            coEvery { synchronizer.isTPQAddress(RECIPIENT) } returns true
            val keystoneAccount =
                mockk<KeystoneAccount> {
                    every { sdkAccount } returns mockk(relaxed = true)
                    every { isSpendable } returns true
                }

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer).createExactInputProposal(keystoneAccount, send(), mockk())
                }

            assertEquals(TPQRecipientRefusal.KEYSTONE, assertIs<TPQRecipientRefusedException>(thrown.cause).refusal)
            coVerify(exactly = 0) { synchronizer.proposeTransfer(any(), any(), any(), any(), any()) }
        }

    @Test
    fun aMemoNoteDepositToATPQOnlyVaultIsRefusedForAKeystoneAccount() =
        runBlocking {
            val keystoneAccount =
                mockk<KeystoneAccount> {
                    every { sdkAccount } returns mockk(relaxed = true)
                    every { isSpendable } returns true
                }
            val synchronizer = sdkSynchronizer { every { network } returns ZcashNetwork.Mainnet }
            coEvery { synchronizer.validateAddress(VAULT) } returns AddressType.Unified
            coEvery { synchronizer.isTPQAddress(VAULT) } returns true

            val thrown =
                assertFailsWith<TransactionProposalNotCreatedException> {
                    dataSource(synchronizer)
                        .createExactInputMemoNoteProposal(keystoneAccount, memoNoteRequest(), mockk())
                }

            assertEquals(TPQRecipientRefusal.KEYSTONE, assertIs<TPQRecipientRefusedException>(thrown.cause).refusal)
            coVerify(exactly = 0) { synchronizer.proposeFulfillingPaymentUri(any(), any(), any()) }
        }

    private fun proposalPaying(amount: Zatoshi): Proposal = mockk { every { totalPaymentAmount() } returns amount }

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

    private suspend fun send(): ZecSend =
        ZecSend(
            destination = WalletAddress.Unified.new(RECIPIENT),
            amount = Zatoshi(AMOUNT),
            memo = Memo(""),
            proposal = null
        )

    private suspend fun tpqSend(): ZecSend =
        ZecSend(
            destination = WalletAddress.TPQ.new(RECIPIENT),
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
}

private const val RECIPIENT = "recipient"

private const val AMOUNT = 100_000L

private const val VAULT = "t1bRYLAuvtUspdxYJmYSHtoHVYbzDNHpy6r"

private const val MAYA_UA =
    "u1fcwchlpy2u0t9hdl8wcku8dmvrhwz6lk0jwj2z56ylxhacpn9jnx5sgftx8kv7s97ay37gclcm495panxkz0pyq5479s7vn" +
        "r90a03sdppp4mupw6vmesh7sf2ym99f4gjl9utaw4eyup53vn7hthu7shms0ct79876xtjk7r8qg4p582"

private const val MEMO = "=:ETH.USDC:0xdestination/u1refund:213858300/3/0:_/nc:15/0"
