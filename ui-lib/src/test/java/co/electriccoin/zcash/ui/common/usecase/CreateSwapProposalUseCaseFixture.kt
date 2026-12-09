package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import io.mockk.mockk

/** A [CreateSwapProposalUseCase] whose collaborators a test does not name are relaxed mocks. */
@Suppress("LongParameterList")
internal fun createSwapProposalUseCase(
    swapRepository: SwapAggregatorRepository = mockk(relaxed = true),
    navigationRouter: NavigationRouter = mockk(relaxed = true),
    navigateToErrorUseCase: NavigateToErrorUseCase = mockk(relaxed = true),
    zashiProposalRepository: ZashiProposalRepository = mockk(relaxed = true),
    keystoneProposalRepository: KeystoneProposalRepository = mockk(relaxed = true),
    ledgerProposalPipeline: LedgerProposalPipeline = mockk(relaxed = true),
    accountDataSource: AccountDataSource = mockk(relaxed = true),
    synchronizerProvider: SynchronizerProvider = mockk(relaxed = true),
    navigateToTooManyNotes: NavigateToTooManyNotesUseCase = mockk(relaxed = true),
) = CreateSwapProposalUseCase(
    swapRepository = swapRepository,
    navigationRouter = navigationRouter,
    navigateToErrorUseCase = navigateToErrorUseCase,
    zashiProposalRepository = zashiProposalRepository,
    keystoneProposalRepository = keystoneProposalRepository,
    ledgerProposalPipeline = ledgerProposalPipeline,
    accountDataSource = accountDataSource,
    synchronizerProvider = synchronizerProvider,
    navigateToTooManyNotes = navigateToTooManyNotes,
)
