package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.zodlAccount
import co.electriccoin.zcash.ui.common.provider.IsTPQBannerDismissedStorageProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RetireTPQHomePromptUseCaseTest {
    @Test
    fun theFirstSpendableTPQFundsRetireThePromptOnce() =
        runTest(UnconfinedTestDispatcher()) {
            val account = MutableStateFlow<WalletAccount?>(zodlAccount())
            val store = store(dismissed = null)
            val job = launch { useCase(account, store)() }

            coVerify(exactly = 0) { store.store(any()) }

            account.value = zodlAccount(tpq = TPQBalance(spendable = Zatoshi(5L), pending = Zatoshi(0L)))
            account.value = zodlAccount(tpq = TPQBalance(spendable = Zatoshi(7L), pending = Zatoshi(0L)))

            coVerify(exactly = 1) { store.store(true) }
            assertTrue(job.isCompleted)
        }

    @Test
    fun pendingTPQFundsOrAnUnloadedBalanceKeepThePrompt() =
        runTest(UnconfinedTestDispatcher()) {
            val account = MutableStateFlow<WalletAccount?>(null)
            val store = store(dismissed = null)
            val job = launch { useCase(account, store)() }

            account.value = zodlAccount(tpq = TPQBalance(spendable = Zatoshi(0L), pending = Zatoshi(5L)))

            coVerify(exactly = 0) { store.store(any()) }
            job.cancel()
        }

    @Test
    fun anAlreadyRetiredPromptIsNotWrittenAgain() =
        runTest(UnconfinedTestDispatcher()) {
            val account =
                MutableStateFlow<WalletAccount?>(
                    zodlAccount(tpq = TPQBalance(spendable = Zatoshi(5L), pending = Zatoshi(0L)))
                )
            val store = store(dismissed = true)

            useCase(account, store)()

            coVerify(exactly = 0) { store.store(any()) }
        }

    private fun useCase(
        account: MutableStateFlow<WalletAccount?>,
        store: IsTPQBannerDismissedStorageProvider
    ) = RetireTPQHomePromptUseCase(
        accountDataSource = mockk<AccountDataSource> { every { selectedAccount } returns account },
        isBannerDismissed = store,
    )

    private fun store(dismissed: Boolean?) =
        mockk<IsTPQBannerDismissedStorageProvider> {
            every { observe() } returns flowOf(dismissed)
            coEvery { store(any()) } just runs
        }
}
