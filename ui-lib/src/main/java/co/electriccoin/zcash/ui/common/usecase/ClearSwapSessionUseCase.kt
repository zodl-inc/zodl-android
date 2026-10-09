package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.pay.PayArgs
import co.electriccoin.zcash.ui.screen.swap.SwapArgs

/**
 * Ends the swap session once the Swap or Pay form has left the back stack, whichever pop removed it: it stops
 * the asset refresh and drops the quote. Clearing a session that is already cleared does nothing more.
 */
class ClearSwapSessionUseCase(
    private val swapRepository: SwapRepository,
) {
    operator fun invoke() {
        swapRepository.clear()
    }

    companion object {
        /**
         * The routes of the forms that own a swap session.
         */
        val SWAP_FORM_ROUTES: Set<String> =
            setOfNotNull(SwapArgs::class.qualifiedName, PayArgs::class.qualifiedName)
    }
}
