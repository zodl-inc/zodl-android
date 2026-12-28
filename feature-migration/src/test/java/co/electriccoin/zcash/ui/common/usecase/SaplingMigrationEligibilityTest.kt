package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.AttentionReason
import cash.z.ecc.android.sdk.MigrationState
import cash.z.ecc.android.sdk.OrchardMigrationSdk
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.migration.MigrationAttentionKind
import co.electriccoin.zcash.ui.common.model.toStorageKeyId
import co.electriccoin.zcash.ui.common.provider.HasSeenMigrationCompleteStorageProvider
import co.electriccoin.zcash.ui.common.provider.MigrationUpgradeNoticeStorageProvider
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessageData
import co.electriccoin.zcash.ui.common.repository.SaplingLeftoverHomeMessageData
import co.electriccoin.zcash.ui.common.repository.SaplingMigrationHomeMessageData
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pure Sapling to Ironwood selection behind the Home banner and the guard, and the step-aside suppression. */
class SaplingMigrationEligibilityTest {
    private val sdkAccount = Account.new(AccountUuid.new(ByteArray(16) { it.toByte() }))
    private val keyId = sdkAccount.accountUuid.toStorageKeyId()
    private val otherSdkAccount = Account.new(AccountUuid.new(ByteArray(16) { (it + 1).toByte() }))

    @Test
    fun aSyncedZodlAccountWithEnoughAvailableSaplingIsEligible() {
        assertNull(ineligibility())
        assertEquals(
            SaplingMigrationHomeMessageData(accountKeyId = keyId, availableZatoshi = 2_000_000L),
            message(),
        )
    }

    @Test
    fun exactlyTheMinimumIsEligibleAndOneZatoshiLessIsNot() {
        assertNull(ineligibility(account = zodl(available = SAPLING_MIGRATION_MIN_ZATOSHI)))
        assertEquals(
            SaplingMigrationIneligibility.BELOW_MINIMUM,
            ineligibility(account = zodl(available = SAPLING_MIGRATION_MIN_ZATOSHI - 1)),
        )
    }

    @Test
    fun onlyTheSelectedAccountAskedAboutIsEligible() {
        assertEquals(SaplingMigrationIneligibility.NOT_SELECTED, ineligibility(account = null))
        assertEquals(SaplingMigrationIneligibility.NOT_SELECTED, ineligibility(account = zodl(isSelected = false)))
        assertEquals(SaplingMigrationIneligibility.NOT_SELECTED, ineligibility(accountKeyId = "other"))
    }

    @Test
    fun aHardwareAccountIsNeverEligible() {
        val keystone =
            KeystoneAccount(
                sdkAccount = sdkAccount,
                unifiedAddress = "u",
                transparentAddress = "t",
                orchardBalance = balance(0L),
                ironwoodBalance = balance(0L),
                transparentBalance = Zatoshi(0L),
                isSelected = true,
            )

        assertEquals(SaplingMigrationIneligibility.NOT_SOFTWARE_ACCOUNT, ineligibility(account = keystone))
        assertNull(message(account = keystone))
    }

    @Test
    fun anUnsyncedWalletIsNotEligible() {
        assertEquals(SaplingMigrationIneligibility.NOT_SYNCED, ineligibility(isFullySynced = false))
    }

    @Test
    fun unknownBalancesAreNotEligible() {
        assertEquals(SaplingMigrationIneligibility.BALANCE_UNKNOWN, ineligibility(account = zodl(sapling = null)))
        assertEquals(SaplingMigrationIneligibility.BALANCE_UNKNOWN, ineligibility(orchardBalanceZatoshi = null))
    }

    @Test
    fun incomingPendingSaplingFundsDoNotBlockTheAvailableBalance() {
        assertNull(ineligibility(account = zodl(sapling = balance(2_000_000L, changePending = 1L))))
        assertNull(ineligibility(account = zodl(sapling = balance(2_000_000L, valuePending = 1L))))
    }

    @Test
    fun theGuardRejectsAPendingOrUnknownMigrationAndAllowsItOnceCleared() =
        runTest {
            val pending = mockk<ObservePendingMigrationUseCase>()
            val account = zodl()
            val guard = guard(accounts = MutableStateFlow(listOf(account)), pendingMigration = pending)

            coEvery { pending.requireNone(sdkAccount.accountUuid) } throws IllegalStateException("pending")
            val error = assertFailsWith<SaplingMigrationIneligibleException> { guard.requireEligible(keyId) }
            assertEquals(SaplingMigrationIneligibility.MIGRATION_PENDING, error.reason)

            coEvery { pending.requireNone(sdkAccount.accountUuid) } returns Unit
            assertEquals(account, guard.requireEligible(keyId))
        }

    @Test
    fun anUnreadMigrationStateIsNotEligible() {
        assertEquals(
            SaplingMigrationIneligibility.MIGRATION_STATE_UNKNOWN,
            ineligibility(isMigrationStateKnown = false, migrationState = null),
        )
    }

    @Test
    fun anActiveOrchardRunIsNotEligible() {
        assertEquals(
            SaplingMigrationIneligibility.MIGRATION_ACTIVE,
            ineligibility(migrationState = mockk<MigrationState.InProgress>()),
        )
        assertEquals(
            SaplingMigrationIneligibility.MIGRATION_ACTIVE,
            ineligibility(migrationState = MigrationState.RequiresAttention(AttentionReason.SyncRequiredBeforeNext)),
        )
    }

    @Test
    fun anOrchardMigrationAwaitingItsSplitIsNotEligible() {
        assertEquals(
            SaplingMigrationIneligibility.MIGRATION_ACTIVE,
            ineligibility(migrationState = MigrationState.SplitPendingConfirmation),
        )
    }

    @Test
    fun aSupersededOrchardMigrationReportedAsReadyToProposeDoesNotBlockTheSaplingMove() {
        val banner =
            migrationMessageFor(
                sdkState = MigrationState.ReadyToPropose,
                snapshot = null,
                hasSeenComplete = false,
                orchardBalanceZatoshi = 0L,
            )

        assertNull(ineligibility(migrationState = MigrationState.ReadyToPropose, orchardMessage = banner))
    }

    @Test
    fun onlyTerminalOrAbsentOrchardStatesLeaveTheSaplingMoveOpen() {
        assertNull(ineligibility(migrationState = MigrationState.NotStarted))
        assertNull(ineligibility(migrationState = MigrationState.ReadyToPropose))
        assertNull(ineligibility(migrationState = MigrationState.Complete))
        assertNull(ineligibility(isMigrationStateKnown = true, migrationState = null))
    }

    @Test
    fun theOrchardOffersRankBelowTheSaplingMove() {
        val migrateNow = MigrationHomeMessageData(isRunActive = false)
        val residue =
            MigrationHomeMessageData(
                isRunActive = false,
                isComplete = true,
                isResidueOnly = true,
                residualBalanceZatoshi = 500_000L,
            )

        assertNotNullMessage(orchardMessage = migrateNow)
        assertNotNullMessage(orchardMessage = residue)
    }

    @Test
    fun everyOtherOrchardMessageRanksAboveTheSaplingMove() {
        listOf(
            MigrationHomeMessageData(isRunActive = true),
            MigrationHomeMessageData(isRunActive = false, isComplete = true),
            MigrationHomeMessageData(isRunActive = true, isReadyToSend = true),
            MigrationHomeMessageData(isRunActive = true, attentionKind = MigrationAttentionKind.PLAN_UPDATE),
            MigrationHomeMessageData(isRunActive = false, isInterruptedByNetworkUpgrade = true),
        ).forEach { orchard ->
            assertEquals(
                SaplingMigrationIneligibility.ORCHARD_MESSAGE_PENDING,
                ineligibility(orchardMessage = orchard),
                "for $orchard",
            )
            assertNull(message(orchardMessage = orchard))
        }
    }

    @Test
    fun anUnseenCelebrationFromTheBannerDecisionBlocksTheSaplingMove() {
        val celebration =
            migrationMessageFor(
                sdkState = MigrationState.Complete,
                snapshot = null,
                hasSeenComplete = false,
                orchardBalanceZatoshi = 0L,
            )

        assertEquals(SaplingMigrationIneligibility.ORCHARD_MESSAGE_PENDING, ineligibility(orchardMessage = celebration))
    }

    @Test
    fun aStepAsideHoldsOnlyAtTheBalanceItWasRecordedAt() {
        assertEquals(
            SaplingMigrationIneligibility.STEPPED_ASIDE,
            ineligibility(steppedAsideAtBalanceZatoshi = 2_000_000L),
        )
        assertNull(ineligibility(steppedAsideAtBalanceZatoshi = 1_999_999L))
        assertTrue(isStepAsideHeld(2_000_000L, 2_000_000L))
        assertFalse(isStepAsideHeld(2_000_000L, 2_000_001L))
        assertFalse(isStepAsideHeld(null, 2_000_000L))
    }

    @Test
    fun theGuardDropsAStepAsideOnceTheBalanceChanges() {
        val guard = SaplingMigrationGuard(mockk(), mockk(), mockk(), mockk(), mockk(), mockk())

        guard.stepAside(keyId, 2_000_000L)
        assertTrue(guard.isSteppedAside(keyId, 2_000_000L))
        assertFalse(guard.isSteppedAside("other", 2_000_000L))

        assertFalse(guard.isSteppedAside(keyId, 2_500_000L))
        assertEquals(emptyMap(), guard.steppedAsideBalances.value)
        // Back at the old balance the offer stays: the step-aside ended when the balance changed.
        assertFalse(guard.isSteppedAside(keyId, 2_000_000L))
    }

    @Test
    fun stepAsidesArePerAccount() {
        val guard = SaplingMigrationGuard(mockk(), mockk(), mockk(), mockk(), mockk(), mockk())

        guard.stepAside("a", 2_000_000L)
        guard.stepAside("b", 3_000_000L)

        assertEquals(mapOf("a" to 2_000_000L, "b" to 3_000_000L), guard.steppedAsideBalances.value)
        assertTrue(guard.isSteppedAside("b", 3_000_000L))
    }

    @Test
    fun theGuardReturnsTheSelectedEligibleAccount() =
        runTest {
            val account = zodl()
            val guard = guard(accounts = MutableStateFlow(listOf(account)))

            assertEquals(account, guard.requireEligible(keyId))
        }

    @Test
    fun theGuardRejectsAnAccountSwitchDuringTheSdkRead() =
        runTest {
            val accounts = MutableStateFlow<List<WalletAccount>?>(listOf(zodl()))
            val guard =
                guard(accounts = accounts) {
                    accounts.value = listOf(zodl(isSelected = false), zodl(sdk = otherSdkAccount, isSelected = true))
                }

            val error = assertFailsWith<SaplingMigrationIneligibleException> { guard.requireEligible(keyId) }
            assertEquals(SaplingMigrationIneligibility.NOT_SELECTED, error.reason)
        }

    @Test
    fun theGuardJudgesTheBalanceReadAfterItsSuspendingReads() =
        runTest {
            val accounts = MutableStateFlow<List<WalletAccount>?>(listOf(zodl()))
            val guard =
                guard(accounts = accounts) {
                    accounts.value = listOf(zodl(available = SAPLING_MIGRATION_MIN_ZATOSHI - 1))
                }

            val error = assertFailsWith<SaplingMigrationIneligibleException> { guard.requireEligible(keyId) }
            assertEquals(SaplingMigrationIneligibility.BELOW_MINIMUM, error.reason)
        }

    @Test
    fun theGuardKeepsSyncGating() =
        runTest {
            val guard =
                guard(
                    accounts = MutableStateFlow(listOf(zodl())),
                    status = Synchronizer.Status.SYNCING,
                )

            val error = assertFailsWith<SaplingMigrationIneligibleException> { guard.requireEligible(keyId) }
            assertEquals(SaplingMigrationIneligibility.NOT_SYNCED, error.reason)
        }

    @Test
    fun theGuardAppliesAStepAsideAtTheCurrentBalance() =
        runTest {
            val guard = guard(accounts = MutableStateFlow(listOf(zodl())))
            guard.stepAside(keyId, 2_000_000L)

            val error = assertFailsWith<SaplingMigrationIneligibleException> { guard.requireEligible(keyId) }
            assertEquals(SaplingMigrationIneligibility.STEPPED_ASIDE, error.reason)
        }

    @Test
    fun aSmallSaplingBalanceNextToIronwoodIsALeftoverAndNotAnOffer() {
        val account = leftover()

        assertNull(leftoverIneligibility(account))
        assertEquals(SaplingLeftoverHomeMessageData(keyId, 500_000L), leftoverMessage(account))
        assertNull(message(account = account))
    }

    @Test
    fun theLeftoverLowerBoundIsExclusive() {
        assertEquals(SaplingMigrationIneligibility.BELOW_MINIMUM, leftoverIneligibility(leftover(available = 10_000L)))
        assertNull(leftoverIneligibility(leftover(available = 10_001L)))
    }

    @Test
    fun theLeftoverUpperBoundIsWhereTheOfferStarts() {
        assertNull(leftoverIneligibility(leftover(available = 999_999L)))
        assertEquals(
            SaplingMigrationIneligibility.ABOVE_LEFTOVER_LIMIT,
            leftoverIneligibility(leftover(available = 1_000_000L)),
        )
        assertNull(leftoverMessage(leftover(available = 1_000_000L)))
        assertEquals(1_000_000L, message(account = leftover(available = 1_000_000L))?.availableZatoshi)
    }

    @Test
    fun pendingFundsThatReachTheOfferAreNotALeftover() {
        listOf(
            balance(500_000L, changePending = 500_000L),
            balance(500_000L, valuePending = 500_000L),
        ).forEach { sapling ->
            assertEquals(
                SaplingMigrationIneligibility.ABOVE_LEFTOVER_LIMIT,
                leftoverIneligibility(zodl(sapling = sapling, ironwood = balance(1L))),
            )
        }
        assertNull(
            leftoverIneligibility(zodl(sapling = balance(500_000L, valuePending = 499_999L), ironwood = balance(1L)))
        )
    }

    @Test
    fun aLeftoverNeedsIronwoodFundsOfAnyKind() {
        assertEquals(
            SaplingMigrationIneligibility.NO_IRONWOOD_FUNDS,
            leftoverIneligibility(leftover(ironwood = balance(0L))),
        )
        assertEquals(SaplingMigrationIneligibility.BALANCE_UNKNOWN, leftoverIneligibility(leftover(ironwood = null)))
        assertNull(leftoverIneligibility(leftover(ironwood = balance(0L, valuePending = 1L))))
        assertNull(leftoverIneligibility(leftover(ironwood = balance(0L, locked = 1L))))
    }

    @Test
    fun aLockedSaplingBalanceIsNoLeftover() {
        assertEquals(
            SaplingMigrationIneligibility.BELOW_MINIMUM,
            leftoverIneligibility(zodl(sapling = balance(0L, locked = 500_000L), ironwood = balance(1L))),
        )
    }

    @Test
    fun aHardwareAccountHasNoLeftover() {
        val keystone =
            KeystoneAccount(
                sdkAccount = sdkAccount,
                unifiedAddress = "u",
                transparentAddress = "t",
                orchardBalance = balance(0L),
                ironwoodBalance = balance(1L),
                transparentBalance = Zatoshi(0L),
                isSelected = true,
            )

        assertEquals(SaplingMigrationIneligibility.NOT_SOFTWARE_ACCOUNT, leftoverIneligibility(keystone))
        assertNull(leftoverMessage(keystone))
    }

    @Test
    fun unknownDataIsNeverALeftover() {
        assertEquals(
            SaplingMigrationIneligibility.BALANCE_UNKNOWN,
            leftoverIneligibility(zodl(sapling = null, ironwood = balance(1L))),
        )
        assertEquals(
            SaplingMigrationIneligibility.BALANCE_UNKNOWN,
            ineligibility(leftover(), orchardBalanceZatoshi = null, purpose = SaplingMigrationPurpose.LEFTOVER),
        )
        assertEquals(
            SaplingMigrationIneligibility.MIGRATION_STATE_UNKNOWN,
            ineligibility(leftover(), isMigrationStateKnown = false, purpose = SaplingMigrationPurpose.LEFTOVER),
        )
        assertEquals(
            SaplingMigrationIneligibility.NOT_SYNCED,
            ineligibility(leftover(), isFullySynced = false, purpose = SaplingMigrationPurpose.LEFTOVER),
        )
    }

    @Test
    fun anActiveRunAndEveryOtherOrchardMessageRankAboveTheLeftover() {
        assertEquals(
            SaplingMigrationIneligibility.MIGRATION_ACTIVE,
            ineligibility(
                leftover(),
                migrationState = MigrationState.SplitPendingConfirmation,
                purpose = SaplingMigrationPurpose.LEFTOVER,
            ),
        )
        listOf(
            MigrationHomeMessageData(isRunActive = true),
            MigrationHomeMessageData(isRunActive = false, isComplete = true),
            MigrationHomeMessageData(isRunActive = true, attentionKind = MigrationAttentionKind.PLAN_UPDATE),
            MigrationHomeMessageData(isRunActive = false, isInterruptedByNetworkUpgrade = true),
        ).forEach { assertNull(leftoverMessage(leftover(), orchardMessage = it), "for $it") }
        assertEquals(
            keyId,
            leftoverMessage(leftover(), orchardMessage = MigrationHomeMessageData(isRunActive = false))?.accountKeyId,
        )
    }

    @Test
    fun setupRefusesALeftoverWhichTheLockScreenAndTheReviewAccept() =
        runTest {
            val account = leftover()
            val guard = guard(accounts = MutableStateFlow(listOf(account)))

            val error = assertFailsWith<SaplingMigrationIneligibleException> { guard.requireEligible(keyId) }
            assertEquals(SaplingMigrationIneligibility.BELOW_MINIMUM, error.reason)
            assertEquals(account, guard.requireLeftover(keyId))
            assertEquals(account, guard.requireMovable(keyId))
        }

    @Test
    fun theReviewAcceptsAnOfferWhichTheLockScreenRefuses() =
        runTest {
            val account = zodl()
            val guard = guard(accounts = MutableStateFlow(listOf(account)))

            assertEquals(account, guard.requireMovable(keyId))
            val error = assertFailsWith<SaplingMigrationIneligibleException> { guard.requireLeftover(keyId) }
            assertEquals(SaplingMigrationIneligibility.ABOVE_LEFTOVER_LIMIT, error.reason)
        }

    @Test
    fun theGuardRejectsALeftoverWhileAMigrationIsPending() =
        runTest {
            val pending = mockk<ObservePendingMigrationUseCase>()
            coEvery { pending.requireNone(sdkAccount.accountUuid) } throws IllegalStateException("pending")
            val guard = guard(accounts = MutableStateFlow(listOf(leftover())), pendingMigration = pending)

            val error = assertFailsWith<SaplingMigrationIneligibleException> { guard.requireLeftover(keyId) }
            assertEquals(SaplingMigrationIneligibility.MIGRATION_PENDING, error.reason)
        }

    /** A guard over [accounts] whose SDK read for [keyId] runs [duringSdkRead] before answering. */
    private fun guard(
        accounts: MutableStateFlow<List<WalletAccount>?>,
        status: Synchronizer.Status = Synchronizer.Status.SYNCED,
        pendingMigration: ObservePendingMigrationUseCase = mockk(relaxed = true),
        duringSdkRead: () -> Unit = {},
    ): SaplingMigrationGuard {
        val sdk =
            mockk<OrchardMigrationSdk> {
                coEvery { getMigrationTransferStates() } returns null
                coEvery { estimatedChainTip() } returns 100L
                coEvery { estimatedSecondsPerBlock() } returns 75L
                coEvery { getMigrationStateUnreconciled() } coAnswers {
                    duringSdkRead()
                    MigrationState.NotStarted
                }
                every { nu7ActivationHeight } returns 0L
            }
        val snapshot = mockk<WalletSnapshot> { every { this@mockk.status } returns status }
        return SaplingMigrationGuard(
            accountDataSource = mockk<AccountDataSource> { every { allAccounts } returns accounts },
            walletSnapshotDataSource =
                mockk<WalletSnapshotDataSource> { every { observe() } returns MutableStateFlow(snapshot) },
            getOrchardMigrationSdk = mockk<GetOrchardMigrationSdkUseCase> { coEvery { this@mockk(keyId) } returns sdk },
            hasSeenMigrationCompleteStorageProvider =
                mockk<HasSeenMigrationCompleteStorageProvider> { coEvery { get() } returns false },
            migrationUpgradeNoticeStorageProvider =
                mockk<MigrationUpgradeNoticeStorageProvider> {
                    every { observePendingForSelected() } returns flowOf(false)
                },
            observePendingMigration = pendingMigration,
        )
    }

    private fun assertNotNullMessage(orchardMessage: MigrationHomeMessageData) {
        assertNull(ineligibility(orchardMessage = orchardMessage))
        assertEquals(keyId, message(orchardMessage = orchardMessage)?.accountKeyId)
    }

    @Suppress("LongParameterList")
    private fun ineligibility(
        account: WalletAccount? = zodl(),
        accountKeyId: String = keyId,
        isFullySynced: Boolean = true,
        isMigrationStateKnown: Boolean = true,
        migrationState: MigrationState? = MigrationState.NotStarted,
        orchardBalanceZatoshi: Long? = 0L,
        orchardMessage: MigrationHomeMessageData? = null,
        steppedAsideAtBalanceZatoshi: Long? = null,
        purpose: SaplingMigrationPurpose = SaplingMigrationPurpose.OFFER,
    ) = saplingMigrationIneligibility(
        account = account,
        accountKeyId = accountKeyId,
        isFullySynced = isFullySynced,
        isMigrationStateKnown = isMigrationStateKnown,
        migrationState = migrationState,
        orchardBalanceZatoshi = orchardBalanceZatoshi,
        orchardMessage = orchardMessage,
        steppedAsideAtBalanceZatoshi = steppedAsideAtBalanceZatoshi,
        purpose = purpose,
    )

    private fun leftoverIneligibility(account: WalletAccount) =
        ineligibility(account = account, purpose = SaplingMigrationPurpose.LEFTOVER)

    private fun leftoverMessage(
        account: WalletAccount,
        orchardMessage: MigrationHomeMessageData? = null,
    ) = saplingLeftoverMessageFor(
        account = account,
        accountKeyId = keyId,
        isFullySynced = true,
        isMigrationStateKnown = true,
        migrationState = MigrationState.NotStarted,
        orchardBalanceZatoshi = 0L,
        orchardMessage = orchardMessage,
    )

    private fun leftover(
        available: Long = 500_000L,
        ironwood: WalletBalance? = balance(1L),
    ) = zodl(available = available, ironwood = ironwood)

    private fun message(
        account: WalletAccount? = zodl(),
        orchardMessage: MigrationHomeMessageData? = null,
    ) = saplingMigrationMessageFor(
        account = account,
        accountKeyId = keyId,
        isFullySynced = true,
        isMigrationStateKnown = true,
        migrationState = MigrationState.NotStarted,
        orchardBalanceZatoshi = 0L,
        orchardMessage = orchardMessage,
    )

    private fun zodl(
        available: Long = 2_000_000L,
        sapling: WalletBalance? = balance(available),
        isSelected: Boolean = true,
        sdk: Account = sdkAccount,
        ironwood: WalletBalance? = balance(0L),
    ) = ZodlAccount(
        sdkAccount = sdk,
        unifiedAddress = "u",
        transparentAddress = "t",
        saplingAddress = "s",
        orchardBalance = balance(0L),
        saplingBalance = sapling,
        ironwoodBalance = ironwood,
        transparentBalance = Zatoshi(0L),
        isSelected = isSelected,
        tpqBalance = TPQBalance.ZERO,
    )

    private fun balance(
        available: Long,
        changePending: Long = 0L,
        valuePending: Long = 0L,
        locked: Long = 0L,
    ) = WalletBalance(
        available = Zatoshi(available),
        changePending = Zatoshi(changePending),
        valuePending = Zatoshi(valuePending),
        locked = Zatoshi(locked),
    )
}
