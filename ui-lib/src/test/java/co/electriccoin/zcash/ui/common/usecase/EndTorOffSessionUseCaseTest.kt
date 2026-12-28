package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProviderImpl
import co.electriccoin.zcash.ui.common.repository.MigrationSendRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.SubmitProposalState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** MOB-1934: ending the session turns Tor on again, which rebuilds the Synchronizer. */
@OptIn(ExperimentalCoroutinesApi::class)
class EndTorOffSessionUseCaseTest {
    private val torProvider = IsTorEnabledStorageProviderImpl(mockk()).apply { turnOffForSession() }
    private val zashi = MutableStateFlow<SubmitProposalState?>(null)
    private val keystone = MutableStateFlow<SubmitProposalState?>(null)
    private val ledger = MutableStateFlow<SubmitProposalState?>(null)
    private val migrationSendRepository = MigrationSendRepositoryImpl()
    private val isTorOff get() = torProvider.offSession != null

    private val endTorOffSession =
        EndTorOffSessionUseCase(
            isTorEnabledStorageProvider = torProvider,
            zashiProposalRepository =
                mockk {
                    every { submitState } returns zashi
                    every { transactionProposal } returns MutableStateFlow(mockk())
                },
            keystoneProposalRepository = mockk { every { submitState } returns keystone },
            ledgerProposalPipeline = mockk { every { submitState } returns ledger },
            migrationSendRepository = migrationSendRepository,
        )

    /** The proposal of [zashi] is open in every test. */
    @Test
    fun anOpenProposalOrAResultDoesNotKeepTorOff() =
        runSessionTest {
            endTorOffSession.onAppStarted()
            assertEquals(false, isTorOff, "at once, without a coroutine")

            torProvider.turnOffForSession()
            zashi.value = RESULT
            endTorOffSession.onAppFinished()
            assertEquals(false, isTorOff)
        }

    @Test
    fun aStartDuringASubmitEndsTheSessionRightAfterIt() =
        runSessionTest {
            for (submit in listOf(zashi, keystone, ledger)) {
                torProvider.turnOffForSession()
                submit.value = SubmitProposalState.Submitting
                endTorOffSession.onAppStarted()
                runCurrent()
                assertEquals(true, isTorOff)

                submit.value = RESULT
                runCurrent()
                assertEquals(false, isTorOff)
            }
        }

    @Test
    fun aMigrationSendIsWaitedForToo() =
        runSessionTest {
            migrationSendRepository.hold(this)
            endTorOffSession.onAppFinished()
            runCurrent()
            assertEquals(true, isTorOff)

            migrationSendRepository.release(this)
            runCurrent()
            assertEquals(false, isTorOff)
        }

    @Test
    fun closingAndStartingTheAppDuringOneSubmitEndsTheSessionAfterIt() =
        runSessionTest {
            zashi.value = SubmitProposalState.Submitting
            endTorOffSession.onAppFinished()
            runCurrent()
            endTorOffSession.onAppStarted()
            runCurrent()
            assertEquals(true, isTorOff)

            zashi.value = RESULT
            runCurrent()
            assertEquals(false, isTorOff)
        }

    @Test
    fun aTorTurnedOffAnewStaysOffAfterTheSubmit() =
        runSessionTest {
            zashi.value = SubmitProposalState.Submitting
            endTorOffSession.onAppFinished()
            endTorOffSession.onAppStarted()
            runCurrent()
            torProvider.turnOffForSession()

            zashi.value = RESULT
            runCurrent()
            assertEquals(true, isTorOff)

            endTorOffSession.onAppFinished()
            assertEquals(false, isTorOff)
        }

    private fun runSessionTest(block: suspend TestScope.() -> Unit) =
        runTest {
            endTorOffSession.scope = backgroundScope
            block()
        }

    private companion object {
        val RESULT = SubmitProposalState.Result(SubmitResult.Error(RuntimeException("no server")))
    }
}
