package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.fixture.WalletAddressFixture
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.InsufficientFundsException
import co.electriccoin.zcash.ui.common.datasource.ProposalDataSourceImpl
import co.electriccoin.zcash.ui.common.datasource.TexUnsupportedOnKSException
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposalNotCreatedException
import co.electriccoin.zcash.ui.common.datasource.Zip321TransactionProposal
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepositoryImpl
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase.Zip321ParseUriValidation
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.contact.AddZashiABContactArgs
import co.electriccoin.zcash.ui.screen.error.ErrorDialog
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.insufficientfunds.InsufficientFundsArgs
import co.electriccoin.zcash.ui.screen.reviewtransaction.ReviewTransactionArgs
import co.electriccoin.zcash.ui.screen.scan.ScanArgs
import co.electriccoin.zcash.ui.screen.scan.ScanFlow
import co.electriccoin.zcash.ui.screen.send.Send
import co.electriccoin.zcash.ui.screen.texunsupported.TEXUnsupportedArgs
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.zecdev.zip321.ZIP321
import org.zecdev.zip321.parser.ParserContext
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The back gesture pops the scanner without telling anyone, so a scan result that arrives later navigates nowhere,
 * prefills no send form and leaves no proposal behind, and never touches a proposal another flow has created since.
 * While the scanner is on top every result navigates as it always did.
 */
class LateScanNavigationTest {
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)

    private var screenOnTop: KClass<*> = ScanArgs::class

    /** Runs right before a command does, as whatever happens between sending it and the navigation host taking it. */
    private var beforeCommand = {}

    private val commands =
        navigationRouter.recordCustomCommands {
            beforeCommand()
            screenOnTop
        }

    private val prefillSend = mockk<PrefillSendUseCase>(relaxed = true)

    private val software = MutableStateFlow<TransactionProposal?>(null)
    private val keystone = MutableStateFlow<TransactionProposal?>(null)
    private val ledger = MutableStateFlow<TransactionProposal?>(null)

    private val softwareRepository =
        mockk<ZashiProposalRepository>(relaxed = true) {
            every { transactionProposal } returns software
            every { clear() } answers { software.value = null }
        }
    private val keystoneRepository =
        mockk<KeystoneProposalRepository>(relaxed = true) {
            every { transactionProposal } returns keystone
            every { clear() } answers { keystone.value = null }
        }
    private val ledgerPipeline =
        mockk<LedgerProposalPipeline>(relaxed = true) {
            every { transactionProposal } returns ledger
            every { clear() } answers { ledger.value = null }
        }

    private val accounts = mockk<AccountDataSource>()

    private var dropped = 0

    private val parsed =
        Zip321ParseUriValidation.Valid(
            zip321Uri = URI,
            payment =
                assertIs<ZIP321.ParserResult.Request>(ZIP321.request(URI, ParserContext.MAINNET, null)).paymentRequest
        )

    @Test
    fun anAddressScannedAfterTheScannerLeftNavigatesAndPrefillsNothing() =
        runTest {
            screenOnTop = HomeArgs::class

            ScanFlow.entries.forEach { onAddressScanned(it) }

            assertTrue(commands.isEmpty())
            verify { prefillSend wasNot Called }
            assertEquals(ScanFlow.entries.size, dropped)
        }

    @Test
    fun anAddressScannedOnTopNavigatesAsBefore() =
        runTest {
            ScanFlow.entries.forEach { onAddressScanned(it) }

            assertEquals(
                setOf(
                    NavigationCommand.Back,
                    replaceWith(AddZashiABContactArgs(ADDRESS)),
                    replaceWith(Send(ADDRESS, cash.z.ecc.sdk.model.AddressType.TRANSPARENT))
                ),
                commands.toSet()
            )
            verify(exactly = 1) { prefillSend.request(PrefillSendData.FromAddressScan(ADDRESS)) }
            assertEquals(0, dropped)
        }

    @Test
    fun aProposalBuiltAfterTheScannerLeftIsDroppedForEveryWallet() =
        runTest {
            screenOnTop = HomeArgs::class

            for (account in listOf(mockk<ZodlAccount>(), mockk<KeystoneAccount>(), mockk<LedgerAccount>())) {
                for (flow in PROPOSING_FLOWS) {
                    proposalsSucceed(account)

                    onZip321Scanned(flow)

                    assertNoProposal()
                }
            }
            assertTrue(commands.isEmpty())
            verify { prefillSend wasNot Called }
            assertEquals(6, dropped)
        }

    @Test
    fun aFailedProposalAfterTheScannerLeftShowsNothing() =
        runTest {
            screenOnTop = HomeArgs::class

            FAILURES.forEach { failure ->
                PROPOSING_FLOWS.forEach { flow ->
                    proposalsFail(failure)
                    onZip321Scanned(flow)
                }
            }
            onZip321Scanned(ScanFlow.ADDRESS_BOOK)
            onZip321Scanned(ScanFlow.SEND, isScanZip321Enabled = false)

            assertTrue(commands.isEmpty())
            verify { prefillSend wasNot Called }
            assertNoProposal()
        }

    @Test
    fun everyResultOnTopNavigatesAsBefore() =
        runTest {
            proposalsSucceed(mockk<ZodlAccount>())
            PROPOSING_FLOWS.forEach { onZip321Scanned(it) }
            FAILURES.forEach { failure ->
                proposalsFail(failure)
                PROPOSING_FLOWS.forEach { onZip321Scanned(it) }
            }

            assertEquals(
                listOf(
                    NavigationCommand.Replace(listOf(Send(), ReviewTransactionArgs)),
                    replaceWith(ReviewTransactionArgs),
                    NavigationCommand.Forward(listOf(TEXUnsupportedArgs(isLedger = false))),
                    NavigationCommand.Forward(listOf(TEXUnsupportedArgs(isLedger = false))),
                    replaceWith(InsufficientFundsArgs),
                    replaceWith(InsufficientFundsArgs),
                    replaceWith(Send()),
                    NavigationCommand.Back,
                    NavigationCommand.Forward(listOf(ErrorDialog)),
                    replaceWith(ErrorDialog),
                ),
                commands
            )
            verify(exactly = 2) { prefillSend.request(any<PrefillSendData.All>()) }
            verify(exactly = 2) { prefillSend.requestFromZip321(parsed.payment) }
            assertNoProposal()
            assertEquals(0, dropped)
        }

    @Test
    fun theProposalStaysForTheReviewItOpensAndThePrefillWaitsForTheNavigation() =
        runTest {
            val created = proposalsSucceed(mockk<ZodlAccount>())
            beforeCommand = { verify { prefillSend wasNot Called } }

            onZip321Scanned(ScanFlow.HOMEPAGE)

            assertSame(created, software.value)
            verifyOrder {
                navigationRouter.custom(any())
                prefillSend.request(any())
            }
        }

    /** The command runs after the scan was handled, and another flow may have created its proposal by then. */
    @Test
    fun aDroppedScanLeavesTheProposalOfANewerFlowAlone() =
        runTest {
            val newer = proposal(amount = 2)
            proposalsSucceed(mockk<ZodlAccount>())
            beforeCommand = {
                screenOnTop = HomeArgs::class
                software.value = newer
            }

            onZip321Scanned(ScanFlow.HOMEPAGE)

            assertSame(newer, software.value)
            assertTrue(commands.isEmpty())
        }

    @Test
    fun aDroppedScanLeavesAnEqualProposalOfANewerFlowAlone() =
        runTest {
            val newer = (proposalsSucceed(mockk<ZodlAccount>()) as Zip321TransactionProposal).copy()
            beforeCommand = {
                screenOnTop = HomeArgs::class
                software.value = null
                software.value = newer
            }

            onZip321Scanned(ScanFlow.HOMEPAGE)

            assertSame(newer, software.value)
        }

    /** Another scanner may be on top by the time the cancelled one gives up, so the route alone does not stop it. */
    @Test
    fun aScannerClearedWhileTheProposalIsBuiltNavigatesNowhereAndLeavesANewerProposal() =
        runTest {
            val newer = proposal(amount = 2)
            val account = mockk<ZodlAccount>(relaxed = true) { every { isSpendable } returns true }
            val isBuilding = Channel<Unit>()
            val synchronizer =
                mockk<Synchronizer> {
                    coEvery { validateAddress(any()) } coAnswers {
                        isBuilding.send(Unit)
                        awaitCancellation()
                    }
                }
            coEvery { accounts.getSelectedAccount() } returns account
            val repository =
                ZashiProposalRepositoryImpl(
                    accountDataSource = accounts,
                    proposalDataSource =
                        ProposalDataSourceImpl(
                            synchronizerProvider = mockk { coEvery { getSynchronizer() } returns synchronizer },
                            persistableWalletProvider = mockk(),
                            signerCapabilitiesProvider = mockk(relaxed = true),
                        ),
                    zashiSpendingKeyDataSource = mockk(),
                    signerCapabilitiesProvider = mockk(relaxed = true),
                    tpqMigrationEntry = mockk(relaxed = true),
                )

            for (flow in PROPOSING_FLOWS) {
                val scan = launch { onZip321Scanned(flow, repository = repository) }
                isBuilding.receive()
                repository.transactionProposal.value = newer
                scan.cancel()
                scan.join()

                assertSame(newer, repository.transactionProposal.value)
                repository.clear()
            }
            assertTrue(commands.isEmpty())
            verify { prefillSend wasNot Called }
        }

    private suspend fun onAddressScanned(flow: ScanFlow) =
        OnAddressScannedUseCase(
            navigationRouter = navigationRouter,
            prefillSend = prefillSend,
            rejectIfSelectedAccountCannotSpend =
                mockk<RejectIfSelectedAccountCannotSpendUseCase> { coEvery { this@mockk(any()) } returns false },
            synchronizerProvider = mockk()
        )(ADDRESS, AddressType.Transparent, ScanArgs(flow)) { dropped++ }

    private suspend fun onZip321Scanned(
        flow: ScanFlow,
        isScanZip321Enabled: Boolean = true,
        repository: ZashiProposalRepository = softwareRepository
    ) = OnZip321ScannedUseCase(
        keystoneProposalRepository = keystoneRepository,
        ledgerProposalPipeline = ledgerPipeline,
        zashiProposalRepository = repository,
        accountDataSource = accounts,
        navigationRouter = navigationRouter,
        prefillSend = prefillSend,
        navigateToErrorUseCase = NavigateToErrorUseCase(navigationRouter)
    )(parsed, ScanArgs(flow, isScanZip321Enabled)) { dropped++ }

    private fun proposalsSucceed(account: WalletAccount): TransactionProposal {
        val proposal = proposal(amount = 1)
        coEvery { accounts.getSelectedAccount() } returns account
        coEvery { softwareRepository.createZip321Proposal(URI) } answers { proposal.also { software.value = it } }
        coEvery { keystoneRepository.createZip321Proposal(URI) } answers { proposal.also { keystone.value = it } }
        coEvery { ledgerPipeline.createZip321Proposal(URI) } answers { proposal.also { ledger.value = it } }
        return proposal
    }

    private fun proposalsFail(failure: Exception) {
        coEvery { accounts.getSelectedAccount() } returns mockk<ZodlAccount>()
        coEvery { softwareRepository.createZip321Proposal(URI) } throws failure
    }

    private fun proposal(amount: Long) =
        Zip321TransactionProposal(
            destination = mockk { every { address } returns ADDRESS },
            amount = Zatoshi(amount),
            memo = Memo(""),
            proposal = mockk()
        )

    private fun assertNoProposal() = listOf(software, keystone, ledger).forEach { assertNull(it.value) }

    private fun replaceWith(route: Any): NavigationCommand = NavigationCommand.Replace(listOf(route))
}

private val ADDRESS = WalletAddressFixture.UNIFIED_ADDRESS_STRING
private val URI = "zcash:$ADDRESS?amount=1"
private val PROPOSING_FLOWS = listOf(ScanFlow.HOMEPAGE, ScanFlow.SEND)
private val FAILURES =
    listOf(
        TexUnsupportedOnKSException(),
        InsufficientFundsException(),
        TransactionProposalNotCreatedException(IllegalStateException("refused")),
        IllegalStateException("boom")
    )
