package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter

class OptInExchangeRateAndTorUseCase(
    private val navigationRouter: NavigationRouter,
    private val setTorEnabled: SetTorEnabledUseCase
) {
    suspend operator fun invoke(optIn: Boolean) {
        setTorEnabled(optIn)
        navigationRouter.back()
    }
}
