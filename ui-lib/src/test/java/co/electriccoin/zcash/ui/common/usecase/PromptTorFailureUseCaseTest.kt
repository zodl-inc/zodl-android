package co.electriccoin.zcash.ui.common.usecase

import androidx.navigation.NavBackStackEntry
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.OnboardingGraph
import co.electriccoin.zcash.ui.common.repository.MigrationSendRepositoryImpl
import co.electriccoin.zcash.ui.entryOf
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.error.SyncErrorArgs
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.home.disconnected.WalletDisconnectedInfo
import co.electriccoin.zcash.ui.screen.ohttpunavailable.OhttpUnavailableArgs
import co.electriccoin.zcash.ui.screen.slowtoroffer.SlowTorOfferArgs
import co.electriccoin.zcash.ui.screen.torfailure.TorFailureArgs
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** MOB-1934: when and how the "Can't connect over Tor" sheet opens and closes. */
@OptIn(ExperimentalCoroutinesApi::class)
class PromptTorFailureUseCaseTest {
    private val prompt = MutableStateFlow<Int?>(null)
    private val foreground = MutableStateFlow(true)
    private val locked = MutableStateFlow(false)
    private val inTransaction = MutableStateFlow(false)
    private val migrationSendRepository = MigrationSendRepositoryImpl()
    private var onTop: KClass<*> = HomeArgs::class
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val commands = navigationRouter.recordCustomCommands { onTop }

    private val promptTorFailure =
        PromptTorFailureUseCase(
            torFailureRepository =
                mockk { every { this@mockk.prompt } returns this@PromptTorFailureUseCaseTest.prompt },
            getSendInProgress =
                GetSendInProgressUseCase(
                    automaticServerRepository = mockk { every { isTransactionInProgress } returns inTransaction },
                    migrationSendRepository = migrationSendRepository
                ),
            applicationStateProvider = mockk { every { isInForeground } returns foreground },
            appAccessLockProvider = mockk { every { isLocked } returns locked },
            navigationRouter = navigationRouter,
        )

    @Test
    fun theSheetOpensOnceAndClosesWithItsReason() =
        runTest {
            start()
            assertEquals(emptyList(), commands)

            prompt.value = 0
            runCurrent()
            assertEquals(listOf(OPEN), commands)
            onTop = TorFailureArgs::class

            foreground.value = false
            runCurrent()
            foreground.value = true
            runCurrent()
            assertEquals(listOf(OPEN), commands)

            prompt.value = null
            runCurrent()
            assertEquals(listOf(OPEN, NavigationCommand.Back), commands)
        }

    @Test
    fun aDismissedSheetStaysClosedUntilTheNextPrompt() =
        runTest {
            start()
            prompt.value = 0
            runCurrent()

            prompt.value = null
            runCurrent()
            assertEquals(listOf(OPEN), commands, "nothing is popped from under a dismissed sheet")

            prompt.value = 0
            runCurrent()
            assertEquals(listOf(OPEN, OPEN), commands)
        }

    @Test
    fun theSheetWaitsForAnUnlockedForegroundAppWithoutATransaction() =
        runTest {
            foreground.value = false
            locked.value = true
            inTransaction.value = true
            prompt.value = 0
            start()

            foreground.value = true
            runCurrent()
            locked.value = false
            runCurrent()
            assertEquals(emptyList(), commands)

            inTransaction.value = false
            runCurrent()
            assertEquals(listOf(OPEN), commands)
        }

    /** Two send screens can overlap: the older one leaves after the newer one has opened. */
    @Test
    fun theSheetWaitsUntilNoMigrationIsBeingSent() =
        runTest {
            migrationSendRepository.hold("first")
            migrationSendRepository.hold("second")
            prompt.value = 0
            start()

            migrationSendRepository.release("first")
            migrationSendRepository.release("first")
            runCurrent()
            assertEquals(emptyList(), commands)

            migrationSendRepository.release("second")
            runCurrent()
            assertEquals(listOf(OPEN), commands)
        }

    @Test
    fun aFailureThatEndsWhileTheSheetWaitsShowsNothing() =
        runTest {
            foreground.value = false
            start()
            prompt.value = 0
            runCurrent()
            prompt.value = null
            runCurrent()
            foreground.value = true
            runCurrent()

            assertEquals(emptyList(), commands)
        }

    @Test
    fun onlyOneConnectionSheetIsEverOpen() =
        runTest {
            start()
            val sheets =
                listOf(
                    OhttpUnavailableArgs::class,
                    SyncErrorArgs::class,
                    WalletDisconnectedInfo::class,
                    SlowTorOfferArgs::class,
                )
            for (sheet in sheets) {
                onTop = sheet
                prompt.value = 0
                runCurrent()
                prompt.value = null
                runCurrent()
            }
            assertEquals(List(4) { NavigationCommand.Replace(listOf(TorFailureArgs)) }, commands)

            onTop = TorFailureArgs::class
            prompt.value = 0
            runCurrent()
            assertEquals(4, commands.size, "a sheet that is already open is not opened again")
        }

    @Test
    fun aSheetClosedByASendOpensAgainAfterIt() =
        runTest {
            start()
            prompt.value = 0
            runCurrent()

            inTransaction.value = true
            runCurrent()
            migrationSendRepository.hold(this)
            inTransaction.value = false
            runCurrent()
            assertEquals(listOf(OPEN), commands)

            migrationSendRepository.release(this)
            runCurrent()
            assertEquals(listOf(OPEN, OPEN), commands)
        }

    /** The sheet has a window of its own, which the lock does not cover. */
    @Test
    fun aSheetClosesWhenTheAppLocksAndOpensAgainAfterUnlocking() =
        runTest {
            start()
            prompt.value = 0
            runCurrent()
            onTop = TorFailureArgs::class

            foreground.value = false
            locked.value = true
            runCurrent()
            assertEquals(listOf(OPEN, NavigationCommand.Back), commands)
            onTop = HomeArgs::class

            foreground.value = true
            runCurrent()
            assertEquals(listOf(OPEN, NavigationCommand.Back), commands)
            locked.value = false
            runCurrent()
            assertEquals(listOf(OPEN, NavigationCommand.Back, OPEN), commands)
        }

    @Test
    fun aSheetDismissedBeforeASendStaysClosedAfterIt() =
        runTest {
            start()
            prompt.value = 0
            runCurrent()
            prompt.value = null
            runCurrent()

            inTransaction.value = true
            runCurrent()
            inTransaction.value = false
            runCurrent()
            assertEquals(listOf(OPEN), commands)
        }

    /** The new UI has no navigation host at first, and the host starts with the onboarding. */
    @Test
    fun aSheetLostWithTheUiOpensAgainOnceTheNewOneShowsTheWallet() =
        runTest {
            start()
            prompt.value = 0
            runCurrent()

            every { navigationRouter.custom(any()) } returns Unit
            prompt.value = 1
            advanceTimeBy(3.seconds)
            val onboarding = entryOf(HomeArgs::class)
            every { onboarding.destination.parent?.route } returns OnboardingGraph::class.qualifiedName
            val answers = mutableListOf<NavigationCommand?>()
            every { navigationRouter.custom(any()) } answers
                { answers += firstArg<(NavBackStackEntry?) -> NavigationCommand?>()(onboarding) }
            advanceTimeBy(3.seconds)
            assertTrue(answers.isNotEmpty())
            assertEquals(emptyList(), answers.filterNotNull())

            val commandsOfNewUi = navigationRouter.recordCustomCommands { onTop }
            advanceTimeBy(30.seconds)
            assertEquals(listOf<NavigationCommand>(OPEN), commandsOfNewUi)
        }

    private fun TestScope.start() {
        backgroundScope.launch { promptTorFailure() }
        runCurrent()
    }

    private companion object {
        val OPEN = NavigationCommand.Forward(listOf(TorFailureArgs))
    }
}
