package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Pczt
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZashiAccount
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A deposit proposal counts as built only once it pays the quote and, for Keystone and Ledger, carries its PCZT;
 * a build cancelled midway leaves nothing behind that the quote screen could confirm.
 */
class CreateSwapProposalUseCaseTest {
    private val quote =
        FakeSwapQuote(
            originAsset = SwapAssetTestFixture.zecAsset(),
            destinationAsset = SwapAssetTestFixture.asset(),
            mode = SwapMode.EXACT_INPUT,
            amountIn = BigDecimal("100"),
            amountInFormatted = BigDecimal.ONE,
            amountOutFormatted = BigDecimal.ONE,
            depositAddress = "deposit",
            destinationAddress = "destination",
            refundAddress = "refund",
            provider = SwapProvider.MAYA
        )

    private val zashiProposal = MutableStateFlow<TransactionProposal?>(null)
    private val keystoneProposal = MutableStateFlow<TransactionProposal?>(null)
    private val ledgerProposal = MutableStateFlow<TransactionProposal?>(null)
    private var keystonePczt: Pczt? = null
    private var ledgerPczt: Pczt? = null

    private val zashiProposalRepository =
        mockk<ZashiProposalRepository>(relaxed = true) {
            every { transactionProposal } returns zashiProposal
            every { clear() } answers { zashiProposal.value = null }
        }
    private val keystoneProposalRepository =
        mockk<KeystoneProposalRepository>(relaxed = true) {
            every { transactionProposal } returns keystoneProposal
            every { getProposalPCZT() } answers { keystonePczt }
            every { clear() } answers {
                keystoneProposal.value = null
                keystonePczt = null
            }
        }
    private val ledgerProposalPipeline =
        mockk<LedgerProposalPipeline>(relaxed = true) {
            every { transactionProposal } returns ledgerProposal
            every { getProposalPCZT() } answers { ledgerPczt }
            every { clear() } answers {
                ledgerProposal.value = null
                ledgerPczt = null
            }
        }
    private val accountDataSource = mockk<AccountDataSource>()

    @Test
    fun aZashiProposalPayingTheQuoteIsBuilt() =
        runBlocking {
            val useCase = useCase(mockk<ZashiAccount>())
            zashiProposal.value = proposal(quote)

            assertTrue(useCase.isBuilt(quote))
        }

    @Test
    fun aProposalOfAnotherQuoteIsNotBuilt() =
        runBlocking {
            val useCase = useCase(mockk<ZashiAccount>())
            zashiProposal.value = proposal(quote, depositAddress = "other-deposit")

            assertFalse(useCase.isBuilt(quote))
        }

    @Test
    fun aKeystoneProposalIsBuiltOnlyWithItsPczt() =
        runBlocking {
            val useCase = useCase(mockk<KeystoneAccount>())
            keystoneProposal.value = proposal(quote)

            assertFalse(useCase.isBuilt(quote))

            keystonePczt = mockk(relaxed = true)
            assertTrue(useCase.isBuilt(quote))
        }

    @Test
    fun aLedgerProposalIsBuiltOnlyWithItsPczt() =
        runBlocking {
            val useCase = useCase(mockk<LedgerAccount>())
            ledgerProposal.value = proposal(quote)

            assertFalse(useCase.isBuilt(quote))

            ledgerPczt = mockk(relaxed = true)
            assertTrue(useCase.isBuilt(quote))
        }

    /**
     * Cancelled while the PCZT is being created (another provider was tapped), the build clears the proposal it
     * had already set, so no proposal without a PCZT is left for the quote screen to accept.
     */
    @Test
    fun aBuildCancelledMidwayLeavesNoPartialProposal() =
        runBlocking {
            val useCase = useCase(mockk<KeystoneAccount>())
            val pcztStarted = CompletableDeferred<Unit>()
            coEvery { keystoneProposalRepository.createExactInputSwapProposal(any(), any()) } coAnswers {
                proposal(quote).also { keystoneProposal.value = it }
            }
            coEvery { keystoneProposalRepository.createPCZTFromProposal() } coAnswers {
                pcztStarted.complete(Unit)
                awaitCancellation()
            }
            val swapRepository = mockk<SwapRepository>(relaxed = true)

            val build = launch { useCase(quote, swapRepository) }
            pcztStarted.await()
            build.cancelAndJoin()

            assertNull(keystoneProposal.value)
            assertFalse(useCase.isBuilt(quote))
            coVerify(exactly = 0) { swapRepository.clearQuote() }
        }

    private suspend fun useCase(account: WalletAccount): CreateSwapProposalUseCase {
        coEvery { accountDataSource.getSelectedAccount() } returns account
        val synchronizer = mockk<Synchronizer> { coEvery { validateAddress(any()) } returns AddressType.Unified }
        return CreateSwapProposalUseCase(
            navigationRouter = mockk(relaxed = true),
            navigateToErrorUseCase = mockk(relaxed = true),
            zashiProposalRepository = zashiProposalRepository,
            keystoneProposalRepository = keystoneProposalRepository,
            ledgerProposalPipeline = ledgerProposalPipeline,
            accountDataSource = accountDataSource,
            synchronizerProvider =
                mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns synchronizer }
        )
    }

    private suspend fun proposal(quote: FakeSwapQuote, depositAddress: String = "deposit") =
        ExactInputSwapTransactionProposal(
            destination = WalletAddress.Unified.new(depositAddress),
            amount = Zatoshi(100),
            memo = Memo(""),
            proposal = mockk<Proposal>(relaxed = true),
            quote = quote,
        )
}
