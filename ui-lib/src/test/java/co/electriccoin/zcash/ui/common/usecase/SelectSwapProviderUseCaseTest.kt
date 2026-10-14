package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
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
 * proposal that pays the newly shown quote, so a NEAR proposal can never be confirmed under a Maya quote.
 */
class SelectSwapProviderUseCaseTest {
    private val createSwapProposal = mockk<CreateSwapProposalUseCase>(relaxed = true)

    @Test
    fun selectingAProviderRebuildsTheProposalForItsQuote() =
        runBlocking {
            val mayaQuote = quote(SwapProvider.MAYA, destinationAsset = SwapAssetTestFixture.asset())
            val repository = repository(SwapQuoteData.Success(mayaQuote))

            SelectSwapProviderUseCase(repository, createSwapProposal)(SwapProvider.MAYA)

            coVerifyOrder {
                createSwapProposal.clearProposals()
                repository.selectProvider(SwapProvider.MAYA)
                createSwapProposal(mayaQuote, repository)
            }
        }

    @Test
    fun noProposalIsBuiltWhenTheProviderHasNoQuote() =
        runBlocking {
            val nearQuote = quote(SwapProvider.NEAR, destinationAsset = SwapAssetTestFixture.asset())
            val repository = repository(SwapQuoteData.Success(nearQuote))

            SelectSwapProviderUseCase(repository, createSwapProposal)(SwapProvider.MAYA)

            coVerify(exactly = 1) { createSwapProposal.clearProposals() }
            coVerify(exactly = 0) { createSwapProposal(any(), any()) }
        }

    @Test
    fun aSwapIntoZecNeedsNoProposal() =
        runBlocking {
            val intoZec = quote(SwapProvider.NEAR, destinationAsset = SwapAssetTestFixture.zecAsset())
            val repository = repository(SwapQuoteData.Success(intoZec))

            SelectSwapProviderUseCase(repository, createSwapProposal)(SwapProvider.NEAR)

            coVerify(exactly = 0) { createSwapProposal(any(), any()) }
        }

    private fun repository(quoteData: SwapQuoteData): SwapAggregatorRepository =
        mockk(relaxed = true) { every { quote } returns MutableStateFlow(quoteData) }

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
