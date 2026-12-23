package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.fixture.WalletAddressFixture
import cash.z.ecc.android.sdk.model.TransactionSizeBound
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.ProposalDataSourceImpl
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.gift.RecordingNavigationRouter
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.SignerCapabilities
import co.electriccoin.zcash.ui.common.provider.SignerCapabilitiesProvider
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepositoryImpl
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase.Zip321ParseUriValidation
import co.electriccoin.zcash.ui.screen.reviewtransaction.ReviewTransactionArgs
import co.electriccoin.zcash.ui.screen.scan.ScanArgs
import co.electriccoin.zcash.ui.screen.scan.ScanFlow
import co.electriccoin.zcash.ui.screen.send.Send
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.zecdev.zip321.ZIP321
import org.zecdev.zip321.parser.ParserContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * A multi-payment request can no longer be [Zip321ParseUriValidation.Valid], but should one ever get that far, the
 * proposal layer refuses it for every wallet type, and the scan flow falls back to the send form instead of reaching
 * a review or a signing step.
 *
 * The software and Keystone paths run their real repositories over the real [ProposalDataSourceImpl]; only the SDK
 * synchronizer is mocked. The Ledger pipeline's implementation lives in the feature-ledger module, which ui-lib tests
 * cannot reach, so it is stood in for by a pipeline that hands the URI to the same data source, as the real one does.
 */
class OnZip321ScannedMultiPaymentTest {
    private val address = WalletAddressFixture.UNIFIED_ADDRESS_STRING

    private val multiPaymentUri = "zcash:$address?amount=0.001&address.1=$TRANSPARENT&amount.1=10"

    private val multiPayment =
        Zip321ParseUriValidation.Valid(
            zip321Uri = multiPaymentUri,
            payment =
                assertIs<ZIP321.ParserResult.Request>(
                    ZIP321.request(multiPaymentUri, ParserContext.MAINNET, null)
                ).paymentRequest
        )

    @Test
    fun aMultiPaymentRequestNeverReachesReviewOrSigningForAnyWalletType() =
        runTest {
            val wallets =
                listOf<WalletAccount>(
                    spendable(mockk<ZodlAccount>()),
                    spendable(mockk<KeystoneAccount>()),
                    spendable(mockk<LedgerAccount>()),
                )
            for (account in wallets) {
                for (flow in listOf(ScanFlow.HOMEPAGE, ScanFlow.SEND)) {
                    val name = "${account::class.simpleName} from $flow"
                    val synchronizer =
                        mockk<Synchronizer> {
                            coEvery { validateAddress(any()) } returns AddressType.Unified
                            coEvery { isTPQAddress(any()) } returns false
                        }
                    val accounts = mockk<AccountDataSource> { coEvery { getSelectedAccount() } returns account }
                    val signerCapabilities =
                        mockk<SignerCapabilitiesProvider> {
                            coEvery { forAccount(any()) } returns SignerCapabilities(BOUND)
                        }
                    val proposals =
                        ProposalDataSourceImpl(
                            synchronizerProvider = mockk { coEvery { getSynchronizer() } returns synchronizer },
                            persistableWalletProvider = mockk(),
                            signerCapabilitiesProvider = signerCapabilities,
                        )
                    val software =
                        ZashiProposalRepositoryImpl(
                            accountDataSource = accounts,
                            proposalDataSource = proposals,
                            zashiSpendingKeyDataSource = mockk(),
                            signerCapabilitiesProvider = signerCapabilities,
                            tpqMigrationEntry = mockk(relaxed = true),
                        )
                    val keystone =
                        KeystoneProposalRepositoryImpl(
                            accountDataSource = accounts,
                            proposalDataSource = proposals,
                            keystoneSDKProvider = mockk(),
                            signerCapabilitiesProvider = signerCapabilities,
                        )
                    val ledgerProposal = MutableStateFlow<TransactionProposal?>(null)
                    val ledger =
                        mockk<LedgerProposalPipeline>(relaxed = true) {
                            every { transactionProposal } returns ledgerProposal
                            coEvery { createZip321Proposal(any()) } coAnswers {
                                proposals
                                    .createZip321Proposal(accounts.getSelectedAccount(), firstArg())
                                    .also { ledgerProposal.value = it }
                            }
                        }
                    val router = RecordingNavigationRouter().apply { routeOnTop = ScanArgs::class }
                    val prefill = mockk<PrefillSendUseCase>(relaxed = true)

                    OnZip321ScannedUseCase(
                        keystoneProposalRepository = keystone,
                        ledgerProposalPipeline = ledger,
                        zashiProposalRepository = software,
                        accountDataSource = accounts,
                        navigationRouter = router,
                        prefillSend = prefill,
                        navigateToErrorUseCase = mockk(relaxed = true),
                    )(multiPayment, ScanArgs(flow))

                    coVerify(exactly = 0) { synchronizer.proposeFulfillingPaymentUri(any(), any(), any()) }
                    coVerify(exactly = 0) { synchronizer.createPcztFromProposal(any(), any(), any()) }
                    coVerify(exactly = 0) { ledger.createPCZTFromProposal() }
                    coVerify(exactly = 0) { prefill.request(any()) }
                    assertNull(software.transactionProposal.value, name)
                    assertNull(keystone.transactionProposal.value, name)
                    assertNull(ledgerProposal.value, name)
                    assertFalse(ReviewTransactionArgs in router.replacedRoutes, name)
                    assertFalse(ReviewTransactionArgs in router.forwardedRoutes, name)
                    if (flow == ScanFlow.HOMEPAGE) {
                        assertEquals(listOf<Any>(Send()), router.replacedRoutes, name)
                    } else {
                        assertEquals(1, router.backCount, name)
                    }
                }
            }
        }

    private fun <T : WalletAccount> spendable(account: T): T =
        account.apply {
            every { isSpendable } returns true
            every { sdkAccount } returns mockk(relaxed = true)
        }

    private companion object {
        const val TRANSPARENT = "t1gXqfSSQt6WfpwyuCU3Wi7sSVZ66DYQ3Po"
        val BOUND = TransactionSizeBound(maxShieldedActions = 42)
    }
}
