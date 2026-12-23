package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.BlockHeight
import cash.z.ecc.android.sdk.model.TPQDraw
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.ZcashNetwork
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.TPQMoveMinimum
import co.electriccoin.zcash.ui.common.repository.TPQMoveRequest
import co.electriccoin.zcash.ui.common.repository.moveMinimums
import co.electriccoin.zcash.ui.common.testPools
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class GetTPQMinMovableUseCaseTest {
    private val network = ZcashNetwork.Testnet
    private val sdkAccount = mockk<Account>()
    private val transparentOnly = mapOf(TransactionPool.TRANSPARENT to TPQDraw.All)

    private fun synchronizerOf(
        tip: BlockHeight?,
        network: ZcashNetwork = this.network
    ) = synchronizerOf(MutableStateFlow(tip), network)

    private fun synchronizerOf(
        tips: MutableStateFlow<BlockHeight?>,
        network: ZcashNetwork = this.network
    ) = mockk<Synchronizer> {
        every { this@mockk.network } returns network
        every { networkHeight } returns tips
    }

    private fun useCase(
        synchronizer: Synchronizer?,
        heights: MutableList<BlockHeight> = mutableListOf()
    ) = useCase(MutableStateFlow(synchronizer), heights)

    private fun useCase(
        synchronizer: MutableStateFlow<Synchronizer?>,
        heights: MutableList<BlockHeight> = mutableListOf()
    ) = GetTPQMinMovableUseCase(
        synchronizerProvider =
            mockk<SynchronizerProvider> {
                every { this@mockk.synchronizer } returns synchronizer
                coEvery { getSynchronizer() } coAnswers { synchronizer.filterNotNull().first() }
            },
        accountDataSource =
            mockk<AccountDataSource> {
                coEvery { getSelectedAccount() } returns
                    mockk<ZodlAccount> { every { sdkAccount } returns this@GetTPQMinMovableUseCaseTest.sdkAccount }
            },
        tpqCoinSpendFee = { _, height ->
            heights += height
            Zatoshi(TPQ_SPEND_ACTIONS * marginalFeeAt(height))
        },
        minimumFee = { _, height -> Zatoshi(GRACE_ACTIONS * marginalFeeAt(height)) },
    )

    /** The height-based marginal fee: 1,000 per action from the reduction height on, else 5,000. */
    private fun marginalFeeAt(height: BlockHeight) = if (height.value >= REDUCTION_HEIGHT) 1_000L else 5_000L

    @Test
    fun theThresholdIsTheTPQSpendFeePlusTheMoveFeeAtTheNextBlock() =
        runTest {
            val heights = mutableListOf<BlockHeight>()

            val min = useCase(synchronizerOf(BlockHeight.new(REDUCTION_HEIGHT + 10)), heights).observe().first()

            assertEquals(Zatoshi(55_000L), min)
            assertEquals(BlockHeight.new(REDUCTION_HEIGHT + 11), heights.first())
        }

    @Test
    fun beforeTheFeeReductionTheThresholdIsFiveTimesHigher() =
        runTest {
            val min = useCase(synchronizerOf(BlockHeight.new(REDUCTION_HEIGHT - 100))).observe().first()

            assertEquals(Zatoshi(275_000L), min)
        }

    @Test
    fun withoutAHeightItUsesTheFirstBlockOfSapling() =
        runTest {
            val heights = mutableListOf<BlockHeight>()

            useCase(synchronizerOf(tip = null), heights).observe().first()

            assertEquals(network.saplingActivationHeight, heights.first())
        }

    @Test
    fun withoutASynchronizerItUsesThePreZip2009Fees() =
        runTest {
            assertEquals(Zatoshi(275_000L), useCase(synchronizer = null).observe().first())
        }

    @Test
    fun aSynchronizerRebuildKeepsTheLastThreshold() =
        runTest {
            val synchronizer = MutableStateFlow<Synchronizer?>(synchronizerOf(BlockHeight.new(REDUCTION_HEIGHT + 10)))
            val useCase = useCase(synchronizer)
            assertEquals(Zatoshi(55_000L), useCase.observe().first())

            synchronizer.value = null
            assertEquals(Zatoshi(55_000L), useCase.observe().first())

            synchronizer.value = synchronizerOf(tip = null)
            assertEquals(Zatoshi(55_000L), useCase.observe().first())
        }

    @Test
    fun aCollectorSeesNoFallbackDuringARebuild() =
        runTest {
            val synchronizer = MutableStateFlow<Synchronizer?>(synchronizerOf(BlockHeight.new(REDUCTION_HEIGHT + 10)))
            val useCase = useCase(synchronizer)
            val seen = mutableListOf<Zatoshi>()
            val job = launch(UnconfinedTestDispatcher(testScheduler)) { useCase.observe().toList(seen) }

            synchronizer.value = null
            synchronizer.value = synchronizerOf(tip = null)
            synchronizer.value = synchronizerOf(BlockHeight.new(REDUCTION_HEIGHT + 20))
            job.cancel()

            assertEquals(listOf(Zatoshi(55_000L)), seen)
        }

    @Test
    fun theLastThresholdIsNotHeldForAnotherNetwork() =
        runTest {
            val synchronizer = MutableStateFlow<Synchronizer?>(synchronizerOf(BlockHeight.new(REDUCTION_HEIGHT + 10)))
            val useCase = useCase(synchronizer)
            assertEquals(Zatoshi(55_000L), useCase.observe().first())

            synchronizer.value = synchronizerOf(tip = null, network = ZcashNetwork.Mainnet)

            assertEquals(Zatoshi(275_000L), useCase.observe().first())
        }

    private fun tipSynchronizer() = synchronizerOf(BlockHeight.new(REDUCTION_HEIGHT + 10))

    @Test
    fun theMinimumOfExactSourcesIsTheCoinSpendFeePlusTheSdkMoveFee() =
        runTest {
            val synchronizer = tipSynchronizer()
            coEvery { synchronizer.getTPQMoveFee(any(), any()) } returns Zatoshi(7_000L)

            val min = useCase(synchronizer).observe(transparentOnly).first()

            assertEquals(Zatoshi(60_000L), min)
            coVerify(exactly = 1) { synchronizer.getTPQMoveFee(sdkAccount, transparentOnly) }
        }

    @Test
    fun whileTheMoveIsNotActiveTheMoveFeeIsTheZip317MinimumFee() =
        runTest {
            val synchronizer = tipSynchronizer()
            coEvery {
                synchronizer.getTPQMoveFee(any(), any())
            } throws TransactionEncoderException.TPQMigrationNotActiveException

            assertEquals(Zatoshi(55_000L), useCase(synchronizer).observe(transparentOnly).first())
        }

    @Test
    fun whileTheWalletMustSyncTheMoveFeeIsTheZip317MinimumFee() =
        runTest {
            val synchronizer = tipSynchronizer()
            coEvery {
                synchronizer.getTPQMoveFee(any(), any())
            } throws TransactionEncoderException.ProposalSyncRequiredException(IllegalStateException("sync"))

            assertEquals(Zatoshi(55_000L), useCase(synchronizer).observe(transparentOnly).first())
        }

    @Test
    fun aMoveTheSdkCannotPriceHasNoMinimum() =
        runTest {
            val synchronizer = tipSynchronizer()
            coEvery {
                synchronizer.getTPQMoveFee(any(), any())
            } throws TransactionEncoderException.TPQMigrationNothingSelectedException

            assertNull(useCase(synchronizer).observe(transparentOnly).first())
        }

    @Test
    fun nothingToMoveHasNoMinimumAndAsksTheSdkNothing() =
        runTest {
            val synchronizer = tipSynchronizer()

            assertNull(useCase(synchronizer).observe(emptyMap()).first())
            coVerify(exactly = 0) { synchronizer.getTPQMoveFee(any(), any()) }
        }

    @Test
    fun aCancelledMoveFeeLookupIsNotTurnedIntoAMinimum() =
        runTest {
            val synchronizer = tipSynchronizer()
            val answer = CompletableDeferred<Zatoshi>()
            coEvery { synchronizer.getTPQMoveFee(any(), any()) } coAnswers { answer.await() }
            val seen = mutableListOf<Zatoshi?>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    useCase(synchronizer).observe(transparentOnly).toList(seen)
                }
            coVerify(exactly = 1) { synchronizer.getTPQMoveFee(sdkAccount, transparentOnly) }

            job.cancel()
            answer.complete(Zatoshi(7_000L))

            assertTrue(job.isCancelled)
            assertEquals(emptyList(), seen)
        }

    @Test
    fun aSelectionTheSdkRefusesAsTooLargeIsReportedAndNotAskedAgainOnTheNextTip() =
        runTest {
            val synchronizer = tipSynchronizer()
            coEvery { synchronizer.getTPQMoveFee(any(), any()) } throws
                TransactionEncoderException.ProposalTooLargeException(RuntimeException("raw"))
            val useCase = useCase(synchronizer)
            val requests = MutableSharedFlow<TPQMoveRequest>()
            val seen = mutableListOf<TPQMoveMinimum?>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    requests.moveMinimums(useCase::observePrice).toList(seen)
                }

            requests.emit(TPQMoveRequest(transparentOnly, testPools()))
            job.cancel()

            assertEquals(TPQMoveMinimum(transparentOnly, minimum = null, isTooLarge = true), seen.last())
            coVerify(exactly = 1) { synchronizer.getTPQMoveFee(sdkAccount, transparentOnly) }
            assertEquals(null, useCase.observe(transparentOnly).first())
        }

    @Test
    fun aBalanceChangeAsksTheSdkAgainForTheSameSources() =
        runTest {
            val synchronizer = tipSynchronizer()
            coEvery { synchronizer.getTPQMoveFee(any(), any()) } returnsMany listOf(Zatoshi(7_000L), Zatoshi(9_000L))
            val useCase = useCase(synchronizer)
            val requests = MutableSharedFlow<TPQMoveRequest>()
            val seen = mutableListOf<TPQMoveMinimum?>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    requests.moveMinimums(useCase::observePrice).toList(seen)
                }

            requests.emit(TPQMoveRequest(transparentOnly, testPools()))
            requests.emit(TPQMoveRequest(transparentOnly, testPools()))
            coVerify(exactly = 1) { synchronizer.getTPQMoveFee(sdkAccount, transparentOnly) }
            assertEquals(TPQMoveMinimum(transparentOnly, Zatoshi(60_000L)), seen.last())

            requests.emit(TPQMoveRequest(transparentOnly, testPools(transparent = 20_000_000L)))
            job.cancel()

            coVerify(exactly = 2) { synchronizer.getTPQMoveFee(sdkAccount, transparentOnly) }
            assertEquals(TPQMoveMinimum(transparentOnly, Zatoshi(62_000L)), seen.last())
        }

    @Test
    fun aNewRequestCancelsTheLookupInFlight() =
        runTest {
            val synchronizer = tipSynchronizer()
            val orchardOnly = mapOf(TransactionPool.ORCHARD to TPQDraw.All)
            var isFirstCancelled = false
            coEvery { synchronizer.getTPQMoveFee(any(), transparentOnly) } coAnswers {
                try {
                    awaitCancellation()
                } finally {
                    isFirstCancelled = true
                }
            }
            coEvery { synchronizer.getTPQMoveFee(any(), orchardOnly) } returns Zatoshi(7_000L)
            val useCase = useCase(synchronizer)
            val requests = MutableSharedFlow<TPQMoveRequest>()
            val seen = mutableListOf<TPQMoveMinimum?>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    requests.moveMinimums(useCase::observePrice).toList(seen)
                }

            requests.emit(TPQMoveRequest(transparentOnly, testPools()))
            coVerify(exactly = 1) { synchronizer.getTPQMoveFee(sdkAccount, transparentOnly) }
            requests.emit(TPQMoveRequest(orchardOnly, testPools()))
            job.cancel()

            assertTrue(isFirstCancelled)
            assertEquals(listOf(null, TPQMoveMinimum(orchardOnly, Zatoshi(60_000L))), seen)
        }

    @Test
    fun aMoveTheSdkCouldNotPriceIsAskedAgainOnTheNextTip() =
        runTest {
            val tips = MutableStateFlow<BlockHeight?>(BlockHeight.new(REDUCTION_HEIGHT + 10))
            val synchronizer = synchronizerOf(tips)
            var calls = 0
            coEvery { synchronizer.getTPQMoveFee(any(), any()) } coAnswers {
                calls++
                if (calls == 1) throw TransactionEncoderException.TPQMigrationNothingSelectedException
                Zatoshi(7_000L)
            }
            val seen = mutableListOf<Zatoshi?>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    useCase(synchronizer).observe(transparentOnly).toList(seen)
                }
            assertEquals(listOf<Zatoshi?>(null), seen)

            tips.value = BlockHeight.new(REDUCTION_HEIGHT + 11)
            job.cancel()

            coVerify(exactly = 2) { synchronizer.getTPQMoveFee(sdkAccount, transparentOnly) }
            assertEquals(listOf(null, Zatoshi(60_000L)), seen)
        }

    @Test
    fun aFallbackMinimumIsAskedAgainOnTheNextTip() =
        runTest {
            val tips = MutableStateFlow<BlockHeight?>(BlockHeight.new(REDUCTION_HEIGHT + 10))
            val synchronizer = synchronizerOf(tips)
            coEvery { synchronizer.getTPQMoveFee(any(), any()) } throws
                TransactionEncoderException.TPQMigrationNotActiveException andThen Zatoshi(7_000L)
            val seen = mutableListOf<Zatoshi?>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    useCase(synchronizer).observe(transparentOnly).toList(seen)
                }

            tips.value = BlockHeight.new(REDUCTION_HEIGHT + 11)
            job.cancel()

            assertEquals(listOf<Zatoshi?>(Zatoshi(55_000L), Zatoshi(60_000L)), seen)
        }

    @Test
    fun aSettledMinimumIsNotAskedAgainOnANewTip() =
        runTest {
            val tips = MutableStateFlow<BlockHeight?>(BlockHeight.new(REDUCTION_HEIGHT + 10))
            val synchronizer = synchronizerOf(tips)
            coEvery { synchronizer.getTPQMoveFee(any(), any()) } returns Zatoshi(7_000L)
            val seen = mutableListOf<Zatoshi?>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    useCase(synchronizer).observe(transparentOnly).toList(seen)
                }

            tips.value = BlockHeight.new(REDUCTION_HEIGHT + 11)
            tips.value = BlockHeight.new(REDUCTION_HEIGHT + 12)
            job.cancel()

            coVerify(exactly = 1) { synchronizer.getTPQMoveFee(sdkAccount, transparentOnly) }
            assertEquals(listOf<Zatoshi?>(Zatoshi(60_000L)), seen)
        }

    @Test
    fun aMinimumPricedWithoutATipAfterARebuildIsAskedAgainOnceTheTipReturns() =
        runTest {
            val synchronizer = MutableStateFlow<Synchronizer?>(tipSynchronizer())
            val useCase = useCase(synchronizer)
            assertEquals(Zatoshi(55_000L), useCase.observe().first())
            val tips = MutableStateFlow<BlockHeight?>(null)
            val rebuilt = synchronizerOf(tips)
            coEvery { rebuilt.getTPQMoveFee(any(), any()) } returnsMany listOf(Zatoshi(20_000L), Zatoshi(7_000L))
            synchronizer.value = rebuilt
            val seen = mutableListOf<Zatoshi?>()
            val job = launch(UnconfinedTestDispatcher(testScheduler)) { useCase.observe(transparentOnly).toList(seen) }
            assertEquals(listOf<Zatoshi?>(Zatoshi(73_000L)), seen)

            tips.value = BlockHeight.new(REDUCTION_HEIGHT + 11)
            tips.value = BlockHeight.new(REDUCTION_HEIGHT + 12)
            job.cancel()

            coVerify(exactly = 2) { rebuilt.getTPQMoveFee(sdkAccount, transparentOnly) }
            assertEquals(listOf<Zatoshi?>(Zatoshi(73_000L), Zatoshi(60_000L)), seen)
        }
}

private const val REDUCTION_HEIGHT = 4_465_026L

/** The logical actions the SDK charges for spending one PQ coin, as `Zip317.tpqCoinSpendFee` reports them. */
private const val TPQ_SPEND_ACTIONS = 53L

private const val GRACE_ACTIONS = 2L
