package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.pay.PayArgs
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import kotlinx.coroutines.flow.filter

/**
 * Ends the swap session once the Swap or Pay form has left the back stack, whichever pop removed it: it stops the
 * asset refresh and drops the quote. Collects forever and is launched once from the application class.
 */
class ObserveSwapSessionEndUseCase(
    private val navigationRouter: NavigationRouter,
    private val swapRepository: SwapRepository,
) {
    suspend operator fun invoke() {
        navigationRouter
            .observeRoutesLeftBackStack()
            .filter { left -> left.any { it in SWAP_FORM_ROUTES } }
            .collect { swapRepository.clear() }
    }

    companion object {
        /**
         * The routes of the forms that own a swap session.
         */
        val SWAP_FORM_ROUTES: Set<String> =
            setOfNotNull(SwapArgs::class.qualifiedName, PayArgs::class.qualifiedName)
    }
}
