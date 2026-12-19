package co.electriccoin.zcash.ui.screen.viewingkey

import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.usecase.SubmitViewOnlyKeyResult
import co.electriccoin.zcash.ui.common.usecase.SubmitViewOnlyKeyUseCase
import co.electriccoin.zcash.ui.common.usecase.ViewOnlyKeyCheckException
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.screen.connecthw.HWWalletEnrollment
import co.electriccoin.zcash.ui.screen.connecthw.date.HWDateArgs
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.ErrorDialog
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.scan.ImageToQrCodeResult
import co.electriccoin.zcash.ui.screen.scan.ScanValidationState
import co.electriccoin.zcash.ui.screen.viewingkey.alreadyimported.AlreadyImportedVKArgs
import co.electriccoin.zcash.ui.screen.viewingkey.importvk.ImportVKArgs
import co.electriccoin.zcash.ui.screen.viewingkey.scan.ScanVKArgs
import co.electriccoin.zcash.ui.screen.viewingkey.scan.ScanVKVM
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.reflect.KClass
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The scanner takes the first importable key and replaces itself with the birthday date screen; a
 * code that is not one opens the invalid-code sheet, which pauses further results until it is
 * closed. A key the SDK fails to read stops the scanner and opens the general error screen on the
 * paste screen.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScanVKVMTest {
    private val routesLeft = MutableSharedFlow<Set<String>>()

    private val navigationRouter =
        mockk<NavigationRouter>(relaxed = true) { every { observeRoutesLeftBackStack() } returns routesLeft }

    private var screenOnTop: KClass<*> = ScanVKArgs::class

    private val commands = navigationRouter.recordCustomCommands { screenOnTop }

    private val results = mutableMapOf<String, SubmitViewOnlyKeyResult>()

    private val submit =
        mockk<SubmitViewOnlyKeyUseCase> {
            coEvery { this@mockk.invoke(any(), any()) } answers {
                if (firstArg<String>() == UNREADABLE) throw ViewOnlyKeyCheckException()
                results.getValue(firstArg())
            }
        }

    private val navigateToError = mockk<NavigateToErrorUseCase>(relaxed = true)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        results[KEY] = SubmitViewOnlyKeyResult.Accepted
        results[OTHER_KEY] = SubmitViewOnlyKeyResult.Accepted
        results[HELD_KEY] = SubmitViewOnlyKeyResult.AlreadyImported
        results[GARBAGE] = SubmitViewOnlyKeyResult.Invalid
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun theFirstImportableKeyReplacesTheScannerWithTheBirthdayDate() =
        runTest {
            val vm = vm()
            collect(vm)

            vm.onScanned(KEY)
            vm.onScanned(OTHER_KEY)
            runCurrent()

            assertEquals(listOf(replaceWith(HWDateArgs(HWWalletEnrollment.ViewOnly))), commands)
            coVerify(exactly = 1) { submit.invoke(any(), any()) }
            assertEquals(ScanValidationState.VALID, vm.state.value.validation)
        }

    @Test
    fun aKeyTheWalletHoldsReplacesTheScannerWithTheAlreadyImportedSheet() =
        runTest {
            val vm = vm()
            collect(vm)

            vm.onScanned(HELD_KEY)
            runCurrent()

            assertEquals(listOf(replaceWith(AlreadyImportedVKArgs)), commands)
        }

    @Test
    fun anInvalidCodeOpensTheSheetAndPausesScanningUntilScanAgain() =
        runTest {
            val vm = vm()
            collect(vm)

            vm.onScanned(GARBAGE)
            runCurrent()
            val sheet = assertNotNull(vm.invalidQrSheet.value)

            vm.onScanned(KEY)
            runCurrent()
            assertTrue(commands.isEmpty())

            sheet.primaryAction.onClick()
            runCurrent()
            assertNull(vm.invalidQrSheet.value)

            vm.onScanned(KEY)
            runCurrent()
            assertEquals(listOf(replaceWith(HWDateArgs(HWWalletEnrollment.ViewOnly))), commands)
        }

    @Test
    fun aKeyTheSdkCannotReadReturnsToThePasteScreenWithTheErrorScreenNotTheSheet() =
        runTest {
            val vm = vm()
            collect(vm)

            vm.onScanned(UNREADABLE)
            runCurrent()

            assertNull(vm.invalidQrSheet.value)
            val navigate = slot<NavigationRouter.(Any) -> Unit>()
            verify(exactly = 1) {
                navigateToError(
                    match { assertIs<ErrorArgs.General>(it).exception is ViewOnlyKeyCheckException },
                    capture(navigate)
                )
            }
            navigate.captured(navigationRouter, ErrorDialog)
            assertEquals(listOf(replaceWith(ErrorDialog)), commands)

            vm.onScanned(KEY)
            runCurrent()
            assertEquals(1, commands.size)
            coVerify(exactly = 1) { submit.invoke(any(), any()) }
        }

    @Test
    fun pasteInsteadHidesTheSheetThenReturnsToThePasteScreen() =
        runTest {
            val vm = vm()
            collect(vm)
            vm.onScanned(GARBAGE)
            runCurrent()

            assertNotNull(assertNotNull(vm.invalidQrSheet.value).secondaryAction).onClick()
            runCurrent()
            assertNull(vm.invalidQrSheet.value)
            assertTrue(commands.isEmpty())

            advanceTimeBy(HIDE_DELAY_MS)
            runCurrent()
            assertEquals(listOf<NavigationCommand>(NavigationCommand.Back), commands)
        }

    @Test
    fun imagesWithoutExactlyOneCodeReportItInline() =
        runTest {
            val vm = vm()
            collect(vm)

            vm.onImageScanned(ImageToQrCodeResult.MultipleCodes)
            runCurrent()
            assertEquals(ScanValidationState.SEVERAL_CODES_FOUND, vm.state.value.validation)

            vm.onImageScanned(ImageToQrCodeResult.NoCode)
            runCurrent()
            assertEquals(ScanValidationState.INVALID_IMAGE, vm.state.value.validation)
        }

    @Test
    fun anImageWithAKeyIsHandledLikeAScan() =
        runTest {
            val vm = vm()
            collect(vm)

            vm.onImageScanned(ImageToQrCodeResult.SingleCode(KEY))
            runCurrent()

            assertEquals(listOf(replaceWith(HWDateArgs(HWWalletEnrollment.ViewOnly))), commands)
        }

    @Test
    fun backLeavesTheScanner() =
        runTest {
            val vm = vm()
            collect(vm)

            assertIs<BackNavigation.PredictiveBack>(vm.state.value.back).onBack()

            verify(exactly = 1) { navigationRouter.back() }
        }

    @Test
    fun backDuringTheCheckCancelsItSoNothingNavigatesLater() =
        runTest {
            val gate = CompletableDeferred<SubmitViewOnlyKeyResult>()
            coEvery { submit.invoke(HELD_KEY, any()) } coAnswers { gate.await() }
            val vm = vm()
            collect(vm)
            vm.onScanned(HELD_KEY)
            runCurrent()

            assertIs<BackNavigation.PredictiveBack>(vm.state.value.back).onBack()
            gate.complete(SubmitViewOnlyKeyResult.Accepted)
            runCurrent()

            verify(exactly = 1) { navigationRouter.back() }
            assertTrue(commands.isEmpty())
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    /** The back gesture pops the scanner without telling the view model, which lives until the exit ends. */
    @Test
    fun aCheckThatEndsAfterTheBackGestureNavigatesNowhere() =
        runTest {
            listOf(KEY, HELD_KEY).forEach { key ->
                val vm = vm()
                collect(vm)
                screenOnTop = ImportVKArgs::class

                vm.onScanned(key)
                runCurrent()

                assertTrue(commands.isEmpty(), key)
            }
            verify(exactly = 0) { navigationRouter.back() }
        }

    @Test
    fun aFailedCheckAfterTheBackGestureOpensNoErrorScreen() =
        runTest {
            val navigate = slot<NavigationRouter.(Any) -> Unit>()
            every { navigateToError(any(), capture(navigate)) } answers {
                navigate.captured(navigationRouter, ErrorDialog)
            }
            val vm = vm()
            collect(vm)
            screenOnTop = ImportVKArgs::class

            vm.onScanned(UNREADABLE)
            runCurrent()

            assertTrue(navigate.isCaptured)
            assertTrue(commands.isEmpty())
        }

    /** The frames under the prompt start no second check, and neither does the same code after it. */
    @Test
    fun aResultDroppedUnderAPromptOpensOnceThePromptCloses() =
        runTest {
            every { navigateToError(any(), any()) } answers {
                secondArg<NavigationRouter.(Any) -> Unit>()(navigationRouter, ErrorDialog)
            }
            listOf(KEY, HELD_KEY, UNREADABLE).forEachIndexed { index, key ->
                val vm = vm()
                collect(vm)
                screenOnTop = ImportVKArgs::class
                repeat(3) {
                    vm.onScanned(key)
                    runCurrent()
                }
                coVerify(exactly = 1) { submit.invoke(key, any()) }
                assertEquals(index, commands.size, key)

                screenOnTop = ScanVKArgs::class
                routesLeft.emit(setOf("prompt"))
                runCurrent()
                coVerify(exactly = 2) { submit.invoke(key, any()) }
                assertEquals(index + 1, commands.size, key)

                vm.onScanned(key)
                routesLeft.emit(setOf("prompt"))
                runCurrent()
                coVerify(exactly = 2) { submit.invoke(key, any()) }
                assertEquals(index + 1, commands.size, key)
            }
        }

    @Test
    fun aDroppedResultIsNotCheckedAgainOnceTheScannerLeftOrItsBackWasTapped() =
        runTest {
            val left = vm()
            val tapped = vm()
            listOf(left, tapped).forEach { collect(it) }
            screenOnTop = ImportVKArgs::class
            left.onScanned(KEY)
            tapped.onScanned(HELD_KEY)
            runCurrent()

            routesLeft.emit(setOf("scanner"))
            runCurrent()
            assertIs<BackNavigation.PredictiveBack>(tapped.state.value.back).onBack()
            coVerify(exactly = 1) { submit.invoke(KEY, any()) }

            screenOnTop = ScanVKArgs::class
            routesLeft.emit(setOf("prompt"))
            runCurrent()

            coVerify(exactly = 1) { submit.invoke(HELD_KEY, any()) }
        }

    @Test
    fun pasteInsteadAfterTheBackGesturePopsNothingElse() =
        runTest {
            val vm = vm()
            collect(vm)
            vm.onScanned(GARBAGE)
            runCurrent()
            assertNotNull(assertNotNull(vm.invalidQrSheet.value).secondaryAction).onClick()
            screenOnTop = ImportVKArgs::class

            advanceTimeBy(HIDE_DELAY_MS)
            runCurrent()

            assertTrue(commands.isEmpty())
            verify(exactly = 0) { navigationRouter.back() }
        }

    private fun replaceWith(route: Any): NavigationCommand = NavigationCommand.Replace(listOf(route))

    private fun vm() =
        ScanVKVM(
            submitViewOnlyKey = submit,
            navigationRouter = navigationRouter,
            navigateToError = navigateToError,
        )

    private fun TestScope.collect(vm: ScanVKVM) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.invalidQrSheet.collect { } }
        runCurrent()
    }

    private companion object {
        const val KEY = "uview1scannedfixture"
        const val OTHER_KEY = "uview1otherfixture"
        const val HELD_KEY = "uview1heldfixture"
        const val GARBAGE = "https://example.com"
        const val UNREADABLE = "uview1unreadablefixture"
        const val HIDE_DELAY_MS = 351L
    }
}
