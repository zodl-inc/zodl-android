package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.RegularTransactionProposal
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.common.zns.ZnsName
import co.electriccoin.zcash.ui.common.zns.ZnsSendRecipient
import co.electriccoin.zcash.ui.common.zns.ZnsSendRecipientRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** The ZNS name of a send is bound to the very proposal created for it, and to no later one. */
class CreateProposalUseCaseTest {
    private val alice = checkNotNull(ZnsName.fromRegistryName("alice"))
    private val proposal =
        mockk<RegularTransactionProposal>(relaxed = true) {
            every { destination.address } returns "u1alice"
        }
    private val zashiProposalRepository =
        mockk<ZashiProposalRepository>(relaxed = true) {
            coEvery { getTransactionProposal() } returns proposal
        }
    private val repository = ZnsSendRecipientRepository()
    private val useCase =
        CreateProposalUseCase(
            keystoneProposalRepository = mockk<KeystoneProposalRepository>(relaxed = true),
            ledgerProposalPipeline = mockk<LedgerProposalPipeline>(relaxed = true),
            zashiProposalRepository = zashiProposalRepository,
            accountDataSource =
                mockk<AccountDataSource> { coEvery { getSelectedAccount() } returns mockk<ZodlAccount>() },
            navigationRouter = mockk(relaxed = true),
            znsSendRecipientRepository = repository,
        )

    @Test
    fun aSendToANameBindsTheNameToItsProposal() =
        runTest {
            useCase(zecSend = mockk(relaxed = true), floor = false, znsRecipient = ZnsSendRecipient(alice, "u1alice"))

            assertEquals(alice, repository.nameFor(proposal))
        }

    @Test
    fun aSendToAnAddressForgetsAnEarlierName() =
        runTest {
            repository.bind(ZnsSendRecipient(alice, "u1alice"), mockk(relaxed = true))

            useCase(zecSend = mockk(relaxed = true), floor = false)

            assertFalse(repository.hasRecipient)
            assertNull(repository.nameFor(proposal))
        }
}
