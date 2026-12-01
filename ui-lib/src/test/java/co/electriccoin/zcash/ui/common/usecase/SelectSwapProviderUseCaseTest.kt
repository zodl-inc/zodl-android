package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import kotlin.test.Test

/**
 * Picking another provider on the quote screen drops the previous proposal, switches the quote and builds the
 * proposal that pays the quote then shown, so a NEAR proposal can never be confirmed under a Maya quote.
 */
class SelectSwapProviderUseCaseTest {
    private val createSwapProposal =
        mockk<CreateSwapProposalUseCase>(relaxed = true) {
            coEvery { build(any(), any(), any()) } returns SwapProposalOutcome.Built
        }
    private val nearQuote = quote(SwapProvider.NEAR, destinationAsset = SwapAssetTestFixture.asset())
    private val mayaQuote = quote(SwapProvider.MAYA, destinationAsset = SwapAssetTestFixture.asset())

    @Test
    fun selectingAProviderRebuildsTheProposalForItsQuote() =
        runBlocking {
            val repository = repository(shown = nearQuote, afterSelection = mayaQuote)

            SelectSwapProviderUseCase(repository, createSwapProposal)(SwapProvider.MAYA)

            coVerifyOrder {
                createSwapProposal.clearProposals()
                repository.selectProvider(SwapProvider.MAYA)
                createSwapProposal.build(mayaQuote, isQuoteScreenOpen = true, round = 0L)
            }
        }

    /**
     * The deposit is built for the round read before the selection, so a round that starts meanwhile makes the
     * build drop its result instead of landing in that round.
     */
    @Test
    fun theProposalIsBuiltForTheRoundReadBeforeTheSelection() =
        runBlocking {
            var round = ROUND
            val repository = repository(shown = nearQuote, afterSelection = mayaQuote)
            every { repository.round } answers { round }
            every { repository.selectProvider(any()) } answers {
                round++
                (repository.quote as MutableStateFlow<SwapQuoteData?>).value = SwapQuoteData.Success(mayaQuote)
            }

            SelectSwapProviderUseCase(repository, createSwapProposal)(SwapProvider.MAYA)

            coVerify(exactly = 1) { createSwapProposal.build(mayaQuote, isQuoteScreenOpen = true, round = ROUND) }
        }

    /** Tapping the provider already shown keeps its fully built proposal; nothing is dropped or rebuilt. */
    @Test
    fun tappingTheShownProviderChangesNothing() =
        runBlocking {
            val repository = repository(shown = mayaQuote, afterSelection = mayaQuote)
            coEvery { createSwapProposal.isBuilt(mayaQuote) } returns true

            SelectSwapProviderUseCase(repository, createSwapProposal)(SwapProvider.MAYA)

            coVerify(exactly = 0) { createSwapProposal.clearProposals() }
            coVerify(exactly = 0) { repository.selectProvider(any()) }
            coVerify(exactly = 0) { createSwapProposal.build(any(), any(), any()) }
        }

    /**
     * The shown provider's proposal is missing or half built, as after a selection cancelled midway or a Keystone
     * or Ledger proposal still without its PCZT: tapping it again rebuilds the proposal instead of leaving Confirm
     * loading.
     */
    @Test
    fun tappingTheShownProviderRebuildsAProposalThatIsNotFullyBuilt() =
        runBlocking {
            val repository = repository(shown = mayaQuote, afterSelection = mayaQuote)
            coEvery { createSwapProposal.isBuilt(mayaQuote) } returns false

            SelectSwapProviderUseCase(repository, createSwapProposal)(SwapProvider.MAYA)

            coVerifyOrder {
                createSwapProposal.clearProposals()
                createSwapProposal.build(mayaQuote, isQuoteScreenOpen = true, round = 0L)
            }
        }

    /** A swap into ZEC needs no proposal, so tapping its provider again builds nothing. */
    @Test
    fun tappingTheShownProviderOfASwapIntoZecChangesNothing() =
        runBlocking {
            val intoZec = quote(SwapProvider.NEAR, destinationAsset = SwapAssetTestFixture.zecAsset())
            val repository = repository(shown = intoZec, afterSelection = intoZec)

            SelectSwapProviderUseCase(repository, createSwapProposal)(SwapProvider.NEAR)

            coVerify(exactly = 0) { createSwapProposal.clearProposals() }
            coVerify(exactly = 0) { createSwapProposal.build(any(), any(), any()) }
        }

    /**
     * A tapped provider without a quote leaves another provider's quote on screen: the proposal is built for that
     * quote, so Confirm does not wait for a proposal nobody builds.
     */
    @Test
    fun theProposalIsBuiltForTheQuoteShownWhenTheSelectionFallsBack() =
        runBlocking {
            val repository = repository(shown = nearQuote, afterSelection = nearQuote)

            SelectSwapProviderUseCase(repository, createSwapProposal)(SwapProvider.MAYA)

            coVerifyOrder {
                createSwapProposal.clearProposals()
                repository.selectProvider(SwapProvider.MAYA)
                createSwapProposal.build(nearQuote, isQuoteScreenOpen = true, round = 0L)
            }
        }

    @Test
    fun aSwapIntoZecNeedsNoProposal() =
        runBlocking {
            val intoZec = quote(SwapProvider.NEAR, destinationAsset = SwapAssetTestFixture.zecAsset())
            val repository = repository(shown = intoZec, afterSelection = intoZec)

            SelectSwapProviderUseCase(repository, createSwapProposal)(SwapProvider.MAYA)

            coVerify(exactly = 0) { createSwapProposal.build(any(), any(), any()) }
        }

    private fun repository(shown: FakeSwapQuote, afterSelection: FakeSwapQuote): SwapAggregatorRepository {
        val quote = MutableStateFlow<SwapQuoteData?>(SwapQuoteData.Success(shown))
        return mockk(relaxed = true) {
            every { this@mockk.quote } returns quote
            every { selectProvider(any()) } answers { quote.value = SwapQuoteData.Success(afterSelection) }
        }
    }

    private fun quote(provider: SwapProvider, destinationAsset: SwapAsset) =
        FakeSwapQuote(
            originAsset = SwapAssetTestFixture.zecAsset(),
            destinationAsset = destinationAsset,
            mode = SwapMode.EXACT_INPUT,
            amountIn = BigDecimal("100"),
            amountInFormatted = BigDecimal.ONE,
            amountOutFormatted = BigDecimal.ONE,
            depositAddress = "deposit",
            destinationAddress = "destination",
            refundAddress = "refund",
            provider = provider
        )
}

private const val ROUND = 7L
