package co.electriccoin.zcash.ui.screen.migration.complete

import androidx.lifecycle.ViewModelStore
import androidx.navigation.NavBackStackEntry
import cash.z.ecc.android.sdk.MigrationState
import cash.z.ecc.android.sdk.MigrationSummary
import cash.z.ecc.android.sdk.OrchardMigrationSdk
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.TransactionSizeBound
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.BaseNavigationCommand
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.ProposalDataSource
import co.electriccoin.zcash.ui.common.datasource.ZashiSpendingKeyDataSource
import co.electriccoin.zcash.ui.common.model.AccountOperationUnsupportedException
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.MutableLce
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.migration.MIGRATION_DUST_THRESHOLD_ZATOSHI
import co.electriccoin.zcash.ui.common.model.migration.MIGRATION_RESIDUAL_MIN_ZATOSHI
import co.electriccoin.zcash.ui.common.model.migration.formatMigrationDuration
import co.electriccoin.zcash.ui.common.provider.HasLockedOrchardDustStorageProvider
import co.electriccoin.zcash.ui.common.provider.HasSeenMigrationCompleteStorageProvider
import co.electriccoin.zcash.ui.common.provider.MigrationNotifier
import co.electriccoin.zcash.ui.common.repository.BiometricRepository
import co.electriccoin.zcash.ui.common.repository.BiometricsCancelledException
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.MigrationSendRepository
import co.electriccoin.zcash.ui.common.repository.MigrationSendRepositoryImpl
import co.electriccoin.zcash.ui.common.usecase.ErrorMapperUseCase
import co.electriccoin.zcash.ui.common.usecase.GetIronwoodBalanceUseCase
import co.electriccoin.zcash.ui.common.usecase.GetOrchardBalanceUseCase
import co.electriccoin.zcash.ui.common.usecase.GetOrchardMigrationSdkUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.IsImmediateMigrationTorRequiredUseCase
import co.electriccoin.zcash.ui.common.usecase.ObservePendingMigrationUseCase
import co.electriccoin.zcash.ui.common.usecase.migrationMessageFor
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.migration.success.MigrationSuccessArgs
import co.electriccoin.zcash.ui.screen.signkeystonetransaction.SignKeystoneTransactionArgs
import co.electriccoin.zcash.work.MigrationScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.reflect.KClass
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import co.electriccoin.zcash.ui.design.R as DesignR

@Suppress("LargeClass")
@OptIn(ExperimentalCoroutinesApi::class)
class MigrationCompleteVMTest {
    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun keystoneAccountWithMigratableResidualBalanceClearsPlanInsteadOfMarkingSeen() =
        runTest {
            // A residual at or above MIGRATION_RESIDUAL_MIN_ZATOSHI is genuinely migratable -- the
            // engine can propose another round for it, so onDone() must clear the plan (not mark
            // seen) and let the home banner re-offer that round.
            val seen = mockk<HasSeenMigrationCompleteStorageProvider>(relaxed = true)
            val router = FakeNavigationRouter()
            val vm =
                vm(
                    seen = seen,
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = MIGRATION_RESIDUAL_MIN_ZATOSHI + 500_000L,
                    router = router,
                )

            vm.state.value // force lazy init to run (StateFlow combine below reads loadLce)
            advanceUntilIdle()
            invokeOnDone(vm)
            advanceUntilIdle()

            coVerify(exactly = 0) { seen.store(true) }
            assertEquals(1, router.backToRootCount)
        }

    @Test
    fun keystoneAccountWithResidualExactlyAtResidualMinClearsPlanInsteadOfMarkingSeen() =
        runTest {
            // Boundary check: exactly-at-residual-min is still migratable (comparison is `>=`).
            val seen = mockk<HasSeenMigrationCompleteStorageProvider>(relaxed = true)
            val router = FakeNavigationRouter()
            val vm =
                vm(
                    seen = seen,
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = MIGRATION_RESIDUAL_MIN_ZATOSHI,
                    router = router,
                )

            advanceUntilIdle()
            invokeOnDone(vm)
            advanceUntilIdle()

            coVerify(exactly = 0) { seen.store(true) }
            assertEquals(1, router.backToRootCount)
        }

    @Test
    fun keystoneAccountWithZeroResidualBalanceMarksSeenInsteadOfClearing() =
        runTest {
            val seen = mockk<HasSeenMigrationCompleteStorageProvider>(relaxed = true)
            val router = FakeNavigationRouter()
            val vm =
                vm(
                    seen = seen,
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = 0L,
                    router = router,
                )

            advanceUntilIdle()
            invokeOnDone(vm)
            advanceUntilIdle()

            coVerify(exactly = 1) { seen.store(true) }
            assertEquals(1, router.backToRootCount)
        }

    @Test
    fun nonKeystoneAccountWithResidualBalanceMarksSeenInsteadOfClearing() =
        runTest {
            // Scope: hot-wallet multi-round continuation is deferred, so a non-Keystone account always
            // takes the terminal path regardless of residual balance.
            val seen = mockk<HasSeenMigrationCompleteStorageProvider>(relaxed = true)
            val router = FakeNavigationRouter()
            val vm =
                vm(
                    seen = seen,
                    account = mockk<ZodlAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = 500_000L,
                    router = router,
                )

            advanceUntilIdle()
            invokeOnDone(vm)
            advanceUntilIdle()

            coVerify(exactly = 1) { seen.store(true) }
            assertEquals(1, router.backToRootCount)
        }

    @Test
    fun keystoneAccountWithDustResidualBelowThresholdMarksSeenInsteadOfClearing() =
        runTest {
            // Pins the fix for Task 3's bug: a bare `> 0L` check used to treat *any* nonzero residual
            // as "more rounds needed", incorrectly clearing the plan even for a genuinely-dust residual
            // well below the real completion threshold.
            val seen = mockk<HasSeenMigrationCompleteStorageProvider>(relaxed = true)
            val router = FakeNavigationRouter()
            val vm =
                vm(
                    seen = seen,
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = MIGRATION_DUST_THRESHOLD_ZATOSHI - 1L,
                    router = router,
                )

            advanceUntilIdle()
            invokeOnDone(vm)
            advanceUntilIdle()

            coVerify(exactly = 1) { seen.store(true) }
            assertEquals(1, router.backToRootCount)
        }

    @Test
    fun keystoneAccountWithResidualExactlyAtThresholdMarksSeenInsteadOfClearing() =
        runTest {
            // Boundary check: exactly-at-threshold is still "done" (comparison is strictly `>`).
            val seen = mockk<HasSeenMigrationCompleteStorageProvider>(relaxed = true)
            val router = FakeNavigationRouter()
            val vm =
                vm(
                    seen = seen,
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = MIGRATION_DUST_THRESHOLD_ZATOSHI,
                    router = router,
                )

            advanceUntilIdle()
            invokeOnDone(vm)
            advanceUntilIdle()

            coVerify(exactly = 1) { seen.store(true) }
            assertEquals(1, router.backToRootCount)
        }

    @Test
    fun onDoneAgreesWithHomeBannerForResidualInTheDustToResidualMinGap() =
        runTest {
            // Regression guard for the threshold discrepancy this test used to reproduce: onDone()'s
            // `moreRoundsNeeded` check used to compare the residual only against
            // MIGRATION_DUST_THRESHOLD_ZATOSHI (0.0001 ZEC) instead of MIGRATION_RESIDUAL_MIN_ZATOSHI
            // (0.01 ZEC) -- the actual engine minimum below which proposeMigrationTransfers() returns
            // NothingToMigrate. For a balance in the gap between the two (e.g. the live-observed
            // 0.005 ZEC / 500_000L zatoshi used by GetHomeMessageUseCaseMigrationTest's own
            // residue-band tests), that made onDone() and the home banner disagree for identical
            // input: onDone() left "seen complete" unset (expecting another round), while the home
            // banner correctly routed to the residue/lock flow for a balance the engine can never
            // actually turn into another round. Both decisions must now agree: this balance marks
            // the completion seen AND the home banner reports it complete.
            val residualInGapZatoshi = 500_000L
            check(residualInGapZatoshi > MIGRATION_DUST_THRESHOLD_ZATOSHI)
            check(residualInGapZatoshi < MIGRATION_RESIDUAL_MIN_ZATOSHI)

            val seen = mockk<HasSeenMigrationCompleteStorageProvider>(relaxed = true)
            val router = FakeNavigationRouter()
            val vm =
                vm(
                    seen = seen,
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = residualInGapZatoshi,
                    router = router,
                )

            advanceUntilIdle()
            invokeOnDone(vm)
            advanceUntilIdle()

            coVerify(exactly = 1) { seen.store(true) }

            val homeMessage =
                migrationMessageFor(
                    sdkState = MigrationState.Complete,
                    snapshot = null,
                    hasSeenComplete = false,
                    orchardBalanceZatoshi = residualInGapZatoshi,
                )
            assertEquals(true, homeMessage?.isComplete)
        }

    @Test
    fun migrateAnywayForZashiAccountSignsAndSubmitsProposalDirectly() =
        runTest {
            val router = FakeNavigationRouter()
            val proposalDataSource = mockk<ProposalDataSource>(relaxed = true)
            val proposal = mockk<Proposal>(relaxed = true)
            val account = mockk<ZodlAccount>(relaxed = true) { every { isSpendable } returns true }
            val seed = FirstClassByteArray(byteArrayOf(1, 2, 3))
            val sdk =
                mockk<OrchardMigrationSdk> {
                    coEvery { proposeImmediateMigration() } returns proposal
                    coEvery { getMigrationSummary() } returns null
                }
            coEvery {
                proposalDataSource.submitTransaction(proposal, account, seed, TransactionSizeBound.CONSENSUS, any())
            } returns SubmitResult.Success(listOf("txid"))

            val vm =
                vm(
                    account = account,
                    orchardBalanceZatoshi = 500_000L,
                    router = router,
                    getOrchardMigrationSdk = sdkUseCase(sdk),
                    zashiSpendingKeyDataSource =
                        mockk {
                            coEvery { useZashiSeed<SubmitResult>(any()) } coAnswers {
                                firstArg<suspend (FirstClassByteArray) -> SubmitResult>().invoke(seed)
                            }
                        },
                    proposalDataSource = proposalDataSource,
                )

            advanceUntilIdle()
            invokeOnMigrateAnyway(vm)
            advanceUntilIdle()

            coVerify(exactly = 1) {
                proposalDataSource.submitTransaction(proposal, account, seed, TransactionSizeBound.CONSENSUS, any())
            }
            assertEquals(listOf<Any>(MigrationSuccessArgs("txid")), router.forwardedRoutes)
        }

    @Test
    fun migrateAnywayForKeystoneAccountBuildsPcztAndNavigatesToSign() =
        runTest {
            val router = FakeNavigationRouter()
            val proposal = mockk<Proposal>(relaxed = true)
            val sdk =
                mockk<OrchardMigrationSdk> {
                    coEvery { proposeImmediateMigration() } returns proposal
                    coEvery { getMigrationSummary() } returns null
                }
            val keystoneProposalRepository = mockk<KeystoneProposalRepository>(relaxed = true)
            val proposalDataSource = mockk<ProposalDataSource>(relaxed = true)

            val vm =
                vm(
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = 500_000L,
                    router = router,
                    getOrchardMigrationSdk = sdkUseCase(sdk),
                    keystoneProposalRepository = keystoneProposalRepository,
                    proposalDataSource = proposalDataSource,
                )

            advanceUntilIdle()
            invokeOnMigrateAnyway(vm)
            advanceUntilIdle()

            coVerify(exactly = 1) { keystoneProposalRepository.setMigrationSweepProposal(proposal, Zatoshi(500_000L)) }
            coVerify(exactly = 1) { keystoneProposalRepository.createPCZTFromProposal() }
            coVerify(exactly = 0) {
                proposalDataSource.submitTransaction(any<Proposal>(), any(), any(), any(), any())
            }
            assertEquals(1, router.forwardedRoutes.count { it == SignKeystoneTransactionArgs })
        }

    @Test
    fun summaryIsReadFromEngineSdkNotTheAppSidePlan() =
        runTest {
            // The Migration Complete summary (amount migrated / transfer count / duration) must come
            // from the engine's persisted migration data via the SDK, not the app-side plan (cleared on
            // completion). Pins that the VM queries the SDK's getMigrationSummary() and never reads the
            // now-obsolete plan for the summary.
            val summary =
                MigrationSummary(
                    totalMigratedZatoshi = 9_779_000_000L,
                    transferCount = 10,
                    firstMinedEpochSeconds = 1_785_281_502L,
                    lastMinedEpochSeconds = 1_785_283_542L,
                )
            val sdk =
                mockk<OrchardMigrationSdk> {
                    coEvery { getMigrationSummary() } returns summary
                }
            val vm =
                vm(
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = 500_000L,
                    router = FakeNavigationRouter(),
                    getOrchardMigrationSdk = mockk { coEvery { this@mockk() } returns sdk },
                )

            vm.state.value // force lazy init to run (loadLce.execute reads the SDK summary)
            advanceUntilIdle()

            coVerify(exactly = 1) { sdk.getMigrationSummary() }
        }

    @Test
    fun residueVariantReadsTotalTransferredFromLiveIronwoodBalanceNotEngineSummary() =
        runTest {
            // MOB-1750: for isResidueOnly, "In Ironwood" must be the live Ironwood pool balance
            // (GetIronwoodBalanceUseCase) -- never the migration engine's campaign-scoped
            // getMigrationSummary(), which can genuinely have no rows for this account (e.g.
            // after a debug migration restart) even though the wallet's real Ironwood balance is
            // nonzero. Pins that the engine summary is never even queried for this variant, and
            // a mismatched summary value (999 ZEC) is ignored in favor of the real balance.
            val sdk =
                mockk<OrchardMigrationSdk> {
                    coEvery { getMigrationSummary() } returns
                        MigrationSummary(
                            totalMigratedZatoshi = 99_900_000_000L,
                            transferCount = 5,
                            firstMinedEpochSeconds = 1_785_281_502L,
                            lastMinedEpochSeconds = 1_785_283_542L,
                        )
                }
            val vm =
                vm(
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = 500_000L,
                    router = FakeNavigationRouter(),
                    args = MigrationCompleteArgs(isResidueOnly = true),
                    ironwoodBalanceZatoshi = 12_450_000L,
                    getOrchardMigrationSdk = mockk { coEvery { this@mockk() } returns sdk },
                )

            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()

            assertEquals(
                stringRes(Zatoshi(12_450_000L)),
                vm.state.value.content
                    ?.summary
                    ?.first()
                    ?.value
            )
            coVerify(exactly = 0) { sdk.getMigrationSummary() }
            collectJob.cancel()
        }

    @Test
    fun durationDoesNotApplyThePrivacyFloorSinceBothTimestampsAreAlreadyMined() =
        runTest {
            // The displayed duration spans the campaign's first to last MINED transfer -- both
            // already public on-chain, so formatMigrationDuration's default pre-broadcast privacy
            // floor must not apply here (applyPrivacyFloor = false), or a short real span would be
            // inflated up to the floor (10 min testnet / 1 hour mainnet) instead of showing its
            // actual duration.
            val firstAt = 1_785_281_502L
            val spanSeconds = 120L // well under either privacy floor
            val summary =
                MigrationSummary(
                    totalMigratedZatoshi = 500_000L,
                    transferCount = 2,
                    firstMinedEpochSeconds = firstAt,
                    lastMinedEpochSeconds = firstAt + spanSeconds,
                )
            val sdk =
                mockk<OrchardMigrationSdk> {
                    coEvery { getMigrationSummary() } returns summary
                }
            val vm =
                vm(
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = 500_000L,
                    router = FakeNavigationRouter(),
                    getOrchardMigrationSdk = mockk { coEvery { this@mockk() } returns sdk },
                )

            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()

            val expected = stringRes(formatMigrationDuration(spanSeconds, applyPrivacyFloor = false))
            assertEquals(
                expected,
                vm.state.value.content
                    ?.summary
                    ?.last()
                    ?.value
            )
            collectJob.cancel()
        }

    /** MOB-1750: MigrationCompleteArgs.isResidueOnly picks the copy and the summary card's rows. */
    @Test
    fun isResidueOnlyArgPropagatesThroughToState() =
        runTest {
            val vm =
                vm(
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = 500_000L,
                    router = FakeNavigationRouter(),
                    args = MigrationCompleteArgs(isResidueOnly = true),
                )

            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()

            assertEquals(
                stringRes(DesignR.string.migrationComplete_residueTitle),
                vm.state.value.content
                    ?.title
            )
            collectJob.cancel()
        }

    @Test
    fun isResidueOnlyDefaultsToFalseForTheOriginalCelebrationVariant() =
        runTest {
            val vm =
                vm(
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = 500_000L,
                    router = FakeNavigationRouter(),
                    args = MigrationCompleteArgs(isResidueOnly = false),
                )

            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()

            assertEquals(
                stringRes(DesignR.string.migrationComplete_title),
                vm.state.value.content
                    ?.title
            )
            collectJob.cancel()
        }

    @Test
    fun migrateAnywayOnAViewOnlyAccountIsRefusedWithoutSigning() =
        runTest {
            val router = FakeNavigationRouter()
            val sdk =
                mockk<OrchardMigrationSdk> {
                    coEvery { proposeImmediateMigration() } returns mockk(relaxed = true)
                    coEvery { getMigrationSummary() } returns null
                }
            val zashiSpendingKeyDataSource = mockk<ZashiSpendingKeyDataSource>(relaxed = true)
            val keystoneProposalRepository = mockk<KeystoneProposalRepository>(relaxed = true)
            val proposalDataSource = mockk<ProposalDataSource>(relaxed = true)
            val vm =
                vm(
                    account = mockk<ViewOnlyAccount>(relaxed = true) { every { isSpendable } returns false },
                    orchardBalanceZatoshi = 500_000L,
                    router = router,
                    getOrchardMigrationSdk = sdkUseCase(sdk),
                    zashiSpendingKeyDataSource = zashiSpendingKeyDataSource,
                    keystoneProposalRepository = keystoneProposalRepository,
                    proposalDataSource = proposalDataSource,
                )

            advanceUntilIdle()
            invokeOnMigrateAnyway(vm)
            advanceUntilIdle()

            val migrateAnywayLce =
                MigrationCompleteVM::class.java
                    .getDeclaredField("migrateAnywayLce")
                    .apply { isAccessible = true }
                    .get(vm) as MutableLce<*>
            val error = assertNotNull(migrateAnywayLce.state.value.error)
            assertEquals(
                AccountOperationUnsupportedException.Kind.VIEW_ONLY,
                assertIs<AccountOperationUnsupportedException>(error.cause).kind
            )
            coVerify(exactly = 0) { zashiSpendingKeyDataSource.useZashiSeed<Any?>(any()) }
            coVerify(exactly = 0) {
                proposalDataSource.submitTransaction(any<Proposal>(), any(), any(), any(), any())
            }
            coVerify(exactly = 0) { keystoneProposalRepository.setMigrationSweepProposal(any(), any()) }
            coVerify(exactly = 0) { keystoneProposalRepository.createPCZTFromProposal() }
            assertEquals(emptyList(), router.forwardedRoutes)
        }

    @Test
    fun migrateAnywayProposesWithRequiredTorWhenTheRequirementHolds() =
        runTest {
            val proposal = mockk<Proposal>(relaxed = true)
            val sdk =
                mockk<OrchardMigrationSdk>(relaxed = true) {
                    coEvery {
                        proposeImmediateMigration(TransactionPool.ORCHARD, TransactionPool.IRONWOOD, true)
                    } returns proposal
                }
            val keystoneProposalRepository = mockk<KeystoneProposalRepository>(relaxed = true)
            val vm =
                vm(
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = 500_000L,
                    router = FakeNavigationRouter(),
                    getOrchardMigrationSdk = sdkUseCase(sdk),
                    keystoneProposalRepository = keystoneProposalRepository,
                    isImmediateMigrationTorRequired = mockk { coEvery { withoutPrompt(any()) } returns true },
                )

            advanceUntilIdle()
            invokeOnMigrateAnyway(vm)
            advanceUntilIdle()

            coVerify(exactly = 0) { sdk.proposeImmediateMigration() }
            coVerify(exactly = 1) { keystoneProposalRepository.setMigrationSweepProposal(proposal, Zatoshi(500_000L)) }
        }

    @Test
    fun migrateAnywayProposesNothingWhenTheTorRequirementCannotBeRead() =
        runTest {
            val sdk = mockk<OrchardMigrationSdk>(relaxed = true)
            val keystoneProposalRepository = mockk<KeystoneProposalRepository>(relaxed = true)
            val proposalDataSource = mockk<ProposalDataSource>(relaxed = true)
            val vm =
                vm(
                    account = mockk<ZodlAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = 500_000L,
                    router = FakeNavigationRouter(),
                    getOrchardMigrationSdk = sdkUseCase(sdk),
                    keystoneProposalRepository = keystoneProposalRepository,
                    proposalDataSource = proposalDataSource,
                    isImmediateMigrationTorRequired =
                        mockk { coEvery { withoutPrompt(any()) } throws IllegalStateException("storage") },
                )

            advanceUntilIdle()
            invokeOnMigrateAnyway(vm)
            advanceUntilIdle()

            coVerify(exactly = 0) { sdk.proposeImmediateMigration() }
            coVerify(exactly = 0) { sdk.proposeImmediateMigration(any(), any(), any()) }
            coVerify(exactly = 0) {
                proposalDataSource.submitTransaction(any<Proposal>(), any(), any(), any(), any())
            }
            coVerify(exactly = 0) { keystoneProposalRepository.setMigrationSweepProposal(any(), any()) }
        }

    @Test
    fun migrateAnywayProposesAndAdoptsNothingWhileAMigrationIsPending() =
        runTest {
            val sdk = mockk<OrchardMigrationSdk>(relaxed = true)
            val keystoneProposalRepository = mockk<KeystoneProposalRepository>(relaxed = true)
            val vm =
                vm(
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = 500_000L,
                    router = FakeNavigationRouter(),
                    getOrchardMigrationSdk = sdkUseCase(sdk),
                    keystoneProposalRepository = keystoneProposalRepository,
                    observePendingMigration =
                        mockk { coEvery { requireNone(any()) } throws IllegalStateException("pending") },
                )

            advanceUntilIdle()
            invokeOnMigrateAnyway(vm)
            advanceUntilIdle()

            coVerify(exactly = 0) { sdk.proposeImmediateMigration() }
            coVerify(exactly = 0) { keystoneProposalRepository.setMigrationSweepProposal(any(), any()) }
        }

    @Test
    fun migrateAnywayRetryIsRefusedWhileTheFirstAttemptIsPending() =
        runTest {
            var isPending = false
            val proposal = mockk<Proposal>(relaxed = true)
            val sdk =
                mockk<OrchardMigrationSdk> {
                    coEvery { proposeImmediateMigration() } returns proposal
                    coEvery { getMigrationSummary() } returns null
                }
            val proposalDataSource = mockk<ProposalDataSource>(relaxed = true)
            coEvery {
                proposalDataSource.submitTransaction(any<Proposal>(), any(), any(), any(), any())
            } returns mockk<SubmitResult.GrpcFailure>()
            val seed = FirstClassByteArray(byteArrayOf(1, 2, 3))
            val vm =
                vm(
                    account = mockk<ZodlAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = 500_000L,
                    router = FakeNavigationRouter(),
                    getOrchardMigrationSdk = sdkUseCase(sdk),
                    zashiSpendingKeyDataSource =
                        mockk {
                            coEvery { useZashiSeed<SubmitResult>(any()) } coAnswers {
                                firstArg<suspend (FirstClassByteArray) -> SubmitResult>().invoke(seed)
                            }
                        },
                    proposalDataSource = proposalDataSource,
                    observePendingMigration = mockk { coEvery { requireNone(any()) } answers { check(!isPending) } },
                )
            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()
            invokeOnMigrateAnyway(vm)
            advanceUntilIdle()
            isPending = true

            val sheet =
                assertNotNull(
                    vm.state.value.content
                        ?.failureSheet
                )
            assertNotNull(sheet.onRetry).invoke()
            advanceUntilIdle()

            coVerify(exactly = 1) {
                proposalDataSource.submitTransaction(any<Proposal>(), any(), any(), any(), any())
            }
            collectJob.cancel()
        }

    @Test
    fun doubleTappedMigrateAnywayProposesOnce() =
        runTest {
            val sdk = mockk<OrchardMigrationSdk>(relaxed = true)
            val vm =
                vm(
                    account = mockk<KeystoneAccount>(relaxed = true) { every { isSpendable } returns true },
                    orchardBalanceZatoshi = 500_000L,
                    router = FakeNavigationRouter(),
                    getOrchardMigrationSdk = sdkUseCase(sdk),
                )
            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()
            val content = assertNotNull(vm.state.value.content)

            content.onMigrateAnyway()
            content.onMigrateAnyway()
            advanceUntilIdle()

            coVerify(exactly = 1) { sdk.proposeImmediateMigration() }
            collectJob.cancel()
        }

    @Test
    fun migrateAnywayHoldsTheMigrationSendForTheWholeSubmitAndItsRetry() =
        runTest {
            val sends = MigrationSendRepositoryImpl()
            var submit = CompletableDeferred<SubmitResult>()
            val vm = sendingVm(sends) { submit.await() }
            val collectJob = launch { vm.state.collect {} }
            advanceUntilIdle()
            assertFalse(sends.isSending.first())

            invokeOnMigrateAnyway(vm)
            advanceUntilIdle()
            assertTrue(sends.isSending.first())
            submit.complete(mockk<SubmitResult.GrpcFailure>())
            advanceUntilIdle()
            assertFalse(sends.isSending.first())

            submit = CompletableDeferred()
            assertNotNull(
                vm.state.value.content
                    ?.failureSheet
                    ?.onRetry
            ).invoke()
            advanceUntilIdle()
            assertTrue(sends.isSending.first())
            submit.complete(SubmitResult.Success(listOf("txid")))
            advanceUntilIdle()
            assertFalse(sends.isSending.first())
            collectJob.cancel()
        }

    @Test
    fun migrateAnywayHoldsNothingAfterAnException() =
        runTest {
            val sends = MigrationSendRepositoryImpl()
            val submit = CompletableDeferred<SubmitResult>()
            val vm = sendingVm(sends) { submit.await() }
            invokeOnMigrateAnyway(vm)
            advanceUntilIdle()
            assertTrue(sends.isSending.first())

            submit.completeExceptionally(IllegalStateException("submit"))
            advanceUntilIdle()
            assertFalse(sends.isSending.first())
        }

    @Test
    fun migrateAnywayHoldsNothingWithoutBiometrics() =
        runTest {
            val sends = mockk<MigrationSendRepository>(relaxed = true)
            val biometrics =
                mockk<BiometricRepository> {
                    coEvery { requestBiometrics(any()) } throws BiometricsCancelledException()
                }
            invokeOnMigrateAnyway(sendingVm(sends, biometrics) { error("not submitted") })
            advanceUntilIdle()

            verify(exactly = 0) { sends.hold(any()) }
        }

    /** The submit can't be cancelled, so it goes on without its screen. */
    @Test
    fun aClosedScreenHoldsTheMigrationSendUntilItsSubmitEnds() =
        runTest {
            val sends = MigrationSendRepositoryImpl()
            val submit = CompletableDeferred<SubmitResult>()
            val vm = sendingVm(sends) { submit.await() }
            val store = ViewModelStore().apply { put("complete", vm) }
            invokeOnMigrateAnyway(vm)
            advanceUntilIdle()

            store.clear()
            advanceUntilIdle()
            assertTrue(sends.isSending.first())

            submit.complete(SubmitResult.Success(listOf("txid")))
            advanceUntilIdle()
            assertFalse(sends.isSending.first())
        }

    private fun sendingVm(
        migrationSendRepository: MigrationSendRepository,
        biometricRepository: BiometricRepository = mockk(relaxed = true),
        submit: suspend () -> SubmitResult,
    ) = vm(
        account = mockk<ZodlAccount>(relaxed = true) { every { isSpendable } returns true },
        orchardBalanceZatoshi = 500_000L,
        router = FakeNavigationRouter(),
        getOrchardMigrationSdk = sdkUseCase(mockk(relaxed = true)),
        zashiSpendingKeyDataSource =
            mockk {
                coEvery { useZashiSeed<SubmitResult>(any()) } coAnswers {
                    firstArg<suspend (FirstClassByteArray) -> SubmitResult>()
                        .invoke(FirstClassByteArray(byteArrayOf(1)))
                }
            },
        biometricRepository = biometricRepository,
        proposalDataSource =
            mockk {
                coEvery { submitTransaction(any<Proposal>(), any(), any(), any(), any()) } coAnswers { submit() }
            },
        migrationSendRepository = migrationSendRepository,
    )

    /** Serves [sdk] both to the summary load (selected account) and to "Migrate anyway" (pinned account). */
    private fun sdkUseCase(sdk: OrchardMigrationSdk) =
        mockk<GetOrchardMigrationSdkUseCase> {
            coEvery { this@mockk() } returns sdk
            coEvery { this@mockk(any()) } returns sdk
        }

    private fun invokeOnDone(vm: MigrationCompleteVM) {
        val onDone = MigrationCompleteVM::class.java.getDeclaredMethod("onDone")
        onDone.isAccessible = true
        onDone.invoke(vm)
    }

    private fun invokeOnMigrateAnyway(vm: MigrationCompleteVM) {
        val onMigrateAnyway = MigrationCompleteVM::class.java.getDeclaredMethod("onMigrateAnyway")
        onMigrateAnyway.isAccessible = true
        onMigrateAnyway.invoke(vm)
    }

    @Suppress("LongParameterList")
    private fun vm(
        seen: HasSeenMigrationCompleteStorageProvider = mockk(relaxed = true),
        account: WalletAccount,
        orchardBalanceZatoshi: Long,
        router: FakeNavigationRouter,
        args: MigrationCompleteArgs = MigrationCompleteArgs(),
        ironwoodBalanceZatoshi: Long = 0L,
        getOrchardMigrationSdk: GetOrchardMigrationSdkUseCase =
            mockk {
                coEvery { this@mockk() } returns mockk(relaxed = true)
            },
        zashiSpendingKeyDataSource: ZashiSpendingKeyDataSource = mockk(relaxed = true),
        biometricRepository: BiometricRepository = mockk(relaxed = true),
        proposalDataSource: ProposalDataSource = mockk(relaxed = true),
        keystoneProposalRepository: KeystoneProposalRepository = mockk(relaxed = true),
        migrationScheduler: MigrationScheduler = mockk(relaxed = true),
        migrationNotifier: MigrationNotifier = mockk(relaxed = true),
        isImmediateMigrationTorRequired: IsImmediateMigrationTorRequiredUseCase =
            mockk { coEvery { withoutPrompt(any()) } returns false },
        observePendingMigration: ObservePendingMigrationUseCase = mockk(relaxed = true),
        migrationSendRepository: MigrationSendRepository = MigrationSendRepositoryImpl(),
    ) = MigrationCompleteVM(
        args = args,
        getOrchardBalance =
            mockk<GetOrchardBalanceUseCase> {
                coEvery { this@mockk() } returns Zatoshi(orchardBalanceZatoshi)
            },
        getIronwoodBalance =
            mockk<GetIronwoodBalanceUseCase> {
                coEvery { this@mockk() } returns Zatoshi(ironwoodBalanceZatoshi)
            },
        hasSeenMigrationCompleteStorageProvider = seen,
        hasLockedOrchardDustStorageProvider =
            mockk<HasLockedOrchardDustStorageProvider>(relaxed = true) {
                // A relaxed mock's default Flow return is empty (never emits), which would starve
                // state's combine() forever -- it only emits once every source has emitted at least
                // once. Tests that read vm.state.value.content need this to actually fire.
                every { observe() } returns flowOf(false)
            },
        getSelectedWalletAccount =
            mockk<GetSelectedWalletAccountUseCase> {
                coEvery { this@mockk() } returns account
            },
        navigationRouter = router,
        errorStateMapper = mockk<ErrorMapperUseCase>(relaxed = true),
        getOrchardMigrationSdk = getOrchardMigrationSdk,
        lockOrchardBalance = mockk(relaxed = true),
        zashiSpendingKeyDataSource = zashiSpendingKeyDataSource,
        biometricRepository = biometricRepository,
        proposalDataSource = proposalDataSource,
        keystoneProposalRepository = keystoneProposalRepository,
        migrationScheduler = migrationScheduler,
        migrationNotifier = migrationNotifier,
        isImmediateMigrationTorRequired = isImmediateMigrationTorRequired,
        observePendingMigration = observePendingMigration,
        migrationSendRepository = migrationSendRepository,
    )

    private class FakeNavigationRouter : NavigationRouter {
        var backToRootCount = 0
        val forwardedRoutes = mutableListOf<Any>()

        override fun forward(vararg routes: Any) {
            forwardedRoutes.addAll(routes)
        }

        override fun replace(vararg routes: Any) = Unit

        override fun replaceAll(vararg routes: Any) = Unit

        override fun replaceFrom(route: KClass<*>, vararg routes: Any) = Unit

        override fun back() = Unit

        override fun backTo(route: KClass<*>) = Unit

        override fun backToAndForward(route: KClass<*>, vararg routes: Any) = Unit

        override fun custom(block: (NavBackStackEntry?) -> NavigationCommand?) = Unit

        override fun backToRoot() {
            backToRootCount++
        }

        override fun observePipeline(): Flow<BaseNavigationCommand> = emptyFlow()

        override fun onBackStackChanged(routes: List<String?>) = Unit

        override fun observeRoutesLeftBackStack(): Flow<Set<String>> = emptyFlow()
    }
}
