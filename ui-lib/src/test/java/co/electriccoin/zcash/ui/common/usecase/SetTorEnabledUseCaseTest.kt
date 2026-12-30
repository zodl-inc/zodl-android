package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.provider.IsSlowTorOfferAnsweredStorageProvider
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import io.mockk.coVerifyOrder
import io.mockk.confirmVerified
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class SetTorEnabledUseCaseTest {
    private val tor = mockk<IsTorEnabledStorageProvider>(relaxed = true)
    private val flag = mockk<IsSlowTorOfferAnsweredStorageProvider>(relaxed = true)
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val setTorEnabled = SetTorEnabledUseCase(tor, flag)
    private val optIn = OptInExchangeRateAndTorUseCase(navigationRouter, setTorEnabled)

    @Test
    fun turningTorOffForGoodForgetsTheAnswerToTheSlowTorOffer() =
        runTest {
            setTorEnabled(false)

            coVerifyOrder {
                tor.store(false)
                flag.clear()
            }
        }

    @Test
    fun turningTorOnKeepsTheAnswer() =
        runTest {
            setTorEnabled(true)

            coVerifyOrder { tor.store(true) }
            confirmVerified(flag)
        }

    @Test
    fun theTorSettingsDoTheSame() =
        runTest {
            optIn(false)

            coVerifyOrder {
                tor.store(false)
                flag.clear()
                navigationRouter.back()
            }
        }
}
