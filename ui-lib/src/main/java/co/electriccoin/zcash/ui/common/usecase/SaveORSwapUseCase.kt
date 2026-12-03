package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.MarkTxAsSwapParams
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import kotlinx.coroutines.flow.first
import java.math.BigDecimal

/** Saves the swap into ZEC on screen. Only NEAR swaps into ZEC, so a quote of any other provider is refused. */
class SaveORSwapUseCase(
    private val swapRepository: SwapRepository,
    private val metadataRepository: MetadataRepository,
    private val navigationRouter: NavigationRouter,
    // private val ephemeralAddressRepository: EphemeralAddressRepository,
) {
    suspend operator fun invoke() {
        val quote = (swapRepository.quote.first() as? SwapQuoteData.Success)?.quote
        if (quote != null && quote.provider != SwapProvider.NEAR) {
            Twig.error { "A swap into ZEC is only saved for NEAR, not ${quote.provider}" }
            return
        }
        if (quote != null) {
            metadataRepository.markTxAsSwap(
                MarkTxAsSwapParams(
                    depositAddress = quote.depositAddress.address,
                    provider = quote.provider.value,
                    origin = quote.originAsset,
                    destination = quote.destinationAsset,
                    totalFees = Zatoshi(0),
                    totalFeesUsd = BigDecimal(0),
                    amountOutFormatted = quote.amountOutFormatted,
                    mode = quote.mode,
                    status = SwapStatus.PENDING,
                )
            )
            // ephemeralAddressRepository.invalidate()
            swapRepository.clear()
            navigationRouter.backToRoot()
        }
    }
}
