package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter

class CancelSwapUseCase(
    private val navigationRouter: NavigationRouter,
) {
    operator fun invoke() {
        navigationRouter.backToRoot()
    }
}
