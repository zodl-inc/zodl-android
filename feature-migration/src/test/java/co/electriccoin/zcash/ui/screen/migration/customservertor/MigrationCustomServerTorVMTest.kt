package co.electriccoin.zcash.ui.screen.migration.customservertor

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.common.provider.IsMigrationTorEnabledStorageProvider
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.migration.battery.MigrationBatteryArgs
import co.electriccoin.zcash.ui.screen.migration.review.MigrationReviewArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class MigrationCustomServerTorVMTest {
    private val router = mockk<NavigationRouter>(relaxed = true)
    private val navigateToError = mockk<NavigateToErrorUseCase>(relaxed = true)
    private val torProvider =
        mockk<IsMigrationTorEnabledStorageProvider>(relaxed = true) {
            coEvery { currentAccountKeyId() } returns "selected"
        }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun vm(args: MigrationCustomServerTorArgs) =
        MigrationCustomServerTorVM(
            args = args,
            navigationRouter = router,
            isMigrationTorEnabledStorageProvider = torProvider,
            navigateToError = navigateToError,
        )

    @Test
    fun orchardImmediateContinuesToReviewWithoutAnAccountKey() =
        runTest {
            val vm = vm(MigrationCustomServerTorArgs(mode = MigrationMode.IMMEDIATE))
            val job = launch { vm.state.collect {} }
            advanceUntilIdle()

            vm.state.value
                ?.onContinueWithoutTor
                ?.invoke()
            advanceUntilIdle()

            coVerify(exactly = 1) { torProvider.store("selected", false) }
            verify(exactly = 1) { router.forward(MigrationReviewArgs(mode = MigrationMode.IMMEDIATE)) }
            job.cancel()
        }

    @Test
    fun navigatesOnceAndOnlyAfterTheChoiceIsSaved() =
        runTest {
            val saved = CompletableDeferred<Unit>()
            coEvery { torProvider.store(any<String>(), any()) } coAnswers { saved.await() }
            val vm = vm(MigrationCustomServerTorArgs(mode = MigrationMode.AUTOMATIC))
            val job = launch { vm.state.collect {} }
            advanceUntilIdle()

            vm.state.value
                ?.onContinueWithoutTor
                ?.invoke()
            vm.state.value
                ?.onContinueWithoutTor
                ?.invoke()
            advanceUntilIdle()
            verify(exactly = 0) { router.forward(MigrationBatteryArgs) }

            saved.complete(Unit)
            advanceUntilIdle()

            coVerify(exactly = 1) { torProvider.store("selected", false) }
            verify(exactly = 1) { router.forward(MigrationBatteryArgs) }
            job.cancel()
        }

    @Test
    fun accountSwitchWritesOnlyTheOriginalAccountAndLeavesTheFlow() =
        runTest {
            val vm = vm(MigrationCustomServerTorArgs(mode = MigrationMode.AUTOMATIC))
            val job = launch { vm.state.collect {} }
            advanceUntilIdle()

            coEvery { torProvider.currentAccountKeyId() } returns "other"
            vm.state.value
                ?.onContinueWithoutTor
                ?.invoke()
            advanceUntilIdle()

            coVerify(exactly = 1) { torProvider.store("selected", false) }
            coVerify(exactly = 0) { torProvider.store("other", any()) }
            verify(exactly = 1) { router.back() }
            verify(exactly = 0) { router.forward(MigrationBatteryArgs) }
            job.cancel()
        }

    @Test
    fun failedSaveShowsAnErrorAndDoesNotNavigate() =
        runTest {
            coEvery { torProvider.store(any<String>(), any()) } throws IllegalStateException("disk")
            val vm = vm(MigrationCustomServerTorArgs(mode = MigrationMode.IMMEDIATE))
            val job = launch { vm.state.collect {} }
            advanceUntilIdle()

            vm.state.value
                ?.onContinueWithoutTor
                ?.invoke()
            advanceUntilIdle()

            verify(exactly = 1) { navigateToError(any<ErrorArgs.General>(), any()) }
            verify(exactly = 0) { router.forward(MigrationReviewArgs(mode = MigrationMode.IMMEDIATE)) }
            job.cancel()
        }

    @Test
    fun orchardAutomaticStillContinuesToBattery() =
        runTest {
            val vm = vm(MigrationCustomServerTorArgs(mode = MigrationMode.AUTOMATIC))
            val job = launch { vm.state.collect {} }
            advanceUntilIdle()

            vm.state.value
                ?.onContinueWithoutTor
                ?.invoke()
            advanceUntilIdle()

            verify(exactly = 1) { router.forward(MigrationBatteryArgs) }
            job.cancel()
        }

    @Test
    fun saplingContinuesToReviewWithTheAccountKey() =
        runTest {
            val vm =
                vm(MigrationCustomServerTorArgs(mode = MigrationMode.IMMEDIATE, saplingAccountKeyId = "sapling-key"))
            val job = launch { vm.state.collect {} }
            advanceUntilIdle()

            vm.state.value
                ?.onContinueWithoutTor
                ?.invoke()
            advanceUntilIdle()

            coVerify(exactly = 1) { torProvider.store("sapling-key", false) }
            verify(exactly = 1) {
                router.forward(MigrationReviewArgs(mode = MigrationMode.IMMEDIATE, saplingAccountKeyId = "sapling-key"))
            }
            job.cancel()
        }

    @Test
    fun saplingArgsRequireTheImmediateMode() {
        assertFailsWith<IllegalArgumentException> {
            MigrationCustomServerTorArgs(mode = MigrationMode.AUTOMATIC, saplingAccountKeyId = "sapling-key")
        }
    }
}
