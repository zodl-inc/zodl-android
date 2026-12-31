package co.electriccoin.zcash.ui.screen.migration.privacy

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
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class MigrationPrivacyVMTest {
    private val navigateToError = mockk<NavigateToErrorUseCase>(relaxed = true)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // Toggling the checkbox must only update local VM state — this is a migration-scoped choice,
    // not the app's global Tor setting, and must not be persisted until the user actually commits
    // via Confirm.
    @Test
    fun togglingCheckboxDoesNotPersistAnything() =
        runTest {
            val torProvider = fakeTorProvider()
            val vm = vm(torProvider = torProvider)
            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()

            vm.state.value
                ?.checkbox
                ?.onClick
                ?.invoke()
            advanceUntilIdle()

            coVerify(exactly = 0) { torProvider.store(any<String>(), any()) }
            collectJob.cancel()
        }

    @Test
    fun confirmPersistsTheCurrentToggleValueIntoTheMigrationScopedProvider() =
        runTest {
            val torProvider = fakeTorProvider()
            val vm = vm(torProvider = torProvider)
            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()

            // Saved value is true; toggle off, then confirm.
            vm.state.value
                ?.checkbox
                ?.onClick
                ?.invoke()
            advanceUntilIdle()
            vm.state.value
                ?.onConfirm
                ?.invoke()
            advanceUntilIdle()

            coVerify(exactly = 1) { torProvider.store("selected", false) }
            collectJob.cancel()
        }

    @Test
    fun confirmWithoutTogglingPersistsDefaultTrue() =
        runTest {
            val torProvider = fakeTorProvider()
            val vm = vm(torProvider = torProvider)
            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()

            vm.state.value
                ?.onConfirm
                ?.invoke()
            advanceUntilIdle()

            coVerify(exactly = 1) { torProvider.store("selected", true) }
            collectJob.cancel()
        }

    @Test
    fun savedOffChoiceIsShownAndKeptOnConfirm() =
        runTest {
            val torProvider = fakeTorProvider(saved = false)
            val vm = vm(torProvider = torProvider)
            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()

            assertEquals(
                false,
                vm.state.value
                    ?.checkbox
                    ?.isChecked
            )
            coVerify(exactly = 0) { torProvider.store(any<String>(), any()) }

            vm.state.value
                ?.onConfirm
                ?.invoke()
            advanceUntilIdle()

            coVerify(exactly = 1) { torProvider.store("selected", false) }
            collectJob.cancel()
        }

    @Test
    fun navigatesOnceAndOnlyAfterTheChoiceIsSaved() =
        runTest {
            val router = mockk<NavigationRouter>(relaxed = true)
            val saved = CompletableDeferred<Unit>()
            val torProvider = fakeTorProvider()
            coEvery { torProvider.store(any<String>(), any()) } coAnswers { saved.await() }
            val vm = vm(router = router, torProvider = torProvider)
            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()

            vm.state.value
                ?.onConfirm
                ?.invoke()
            vm.state.value
                ?.onConfirm
                ?.invoke()
            advanceUntilIdle()
            verify(exactly = 0) { router.forward(MigrationBatteryArgs) }

            saved.complete(Unit)
            advanceUntilIdle()

            coVerify(exactly = 1) { torProvider.store("selected", true) }
            verify(exactly = 1) { router.forward(MigrationBatteryArgs) }
            collectJob.cancel()
        }

    @Test
    fun failedSaveDoesNotNavigate() =
        runTest {
            val router = mockk<NavigationRouter>(relaxed = true)
            val torProvider = fakeTorProvider()
            coEvery { torProvider.store(any<String>(), any()) } throws IllegalStateException("disk")
            val vm = vm(router = router, torProvider = torProvider)
            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()

            vm.state.value
                ?.onConfirm
                ?.invoke()
            advanceUntilIdle()

            verify(exactly = 0) { router.forward(MigrationBatteryArgs) }
            verify(exactly = 1) { navigateToError(any<ErrorArgs.General>(), any()) }
            collectJob.cancel()
        }

    @Test
    fun accountSwitchWritesOnlyTheOriginalAccountAndLeavesTheFlow() =
        runTest {
            val router = mockk<NavigationRouter>(relaxed = true)
            val torProvider = fakeTorProvider()
            val vm = vm(router = router, torProvider = torProvider)
            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()

            coEvery { torProvider.currentAccountKeyId() } returns "other"
            vm.state.value
                ?.onConfirm
                ?.invoke()
            advanceUntilIdle()

            coVerify(exactly = 1) { torProvider.store("selected", true) }
            coVerify(exactly = 0) { torProvider.store("other", any()) }
            verify(exactly = 1) { router.back() }
            verify(exactly = 0) { router.forward(MigrationBatteryArgs) }
            collectJob.cancel()
        }

    @Test
    fun saplingConfirmKeepsTheTorChoiceAndCarriesTheAccountKeyIntoReview() =
        runTest {
            val router = mockk<NavigationRouter>(relaxed = true)
            val torProvider = fakeTorProvider()
            val vm =
                vm(
                    mode = MigrationMode.IMMEDIATE,
                    router = router,
                    torProvider = torProvider,
                    saplingAccountKeyId = "sapling-key",
                )
            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()

            vm.state.value
                ?.onConfirm
                ?.invoke()
            advanceUntilIdle()

            coVerify(exactly = 1) { torProvider.store("sapling-key", true) }
            verify(exactly = 1) {
                router.forward(MigrationReviewArgs(mode = MigrationMode.IMMEDIATE, saplingAccountKeyId = "sapling-key"))
            }
            collectJob.cancel()
        }

    @Test
    fun saplingArgsRequireTheImmediateMode() {
        assertFailsWith<IllegalArgumentException> {
            MigrationPrivacyArgs(mode = MigrationMode.AUTOMATIC, saplingAccountKeyId = "sapling-key")
        }
    }

    private fun fakeTorProvider(saved: Boolean = true) =
        mockk<IsMigrationTorEnabledStorageProvider>(relaxed = true) {
            coEvery { currentAccountKeyId() } returns "selected"
            coEvery { this@mockk.get(any<String>()) } returns saved
        }

    private fun vm(
        mode: MigrationMode = MigrationMode.AUTOMATIC,
        router: NavigationRouter = mockk(relaxed = true),
        torProvider: IsMigrationTorEnabledStorageProvider = fakeTorProvider(),
        saplingAccountKeyId: String? = null,
    ) = MigrationPrivacyVM(
        args = MigrationPrivacyArgs(mode = mode, saplingAccountKeyId = saplingAccountKeyId),
        navigationRouter = router,
        isMigrationTorEnabledStorageProvider = torProvider,
        navigateToError = navigateToError,
    )
}
